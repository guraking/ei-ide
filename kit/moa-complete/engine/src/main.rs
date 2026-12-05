//! Moa 코드 완성 계산기. Qwen2.5-Coder 계열(Qwen2 구조) 모델을 CPU 로 돌려 커서 자리에 들어갈 글을 만든다.
//!
//! 명령
//!   moa-complete convert <HF 폴더> <model.gguf>
//!       config.json · model.safetensors 를 읽어 행렬은 Q8_0, 나머지(편향 · 정규화)는 f32 로 gguf 한 파일에 쓴다.
//!   moa-complete serve <모델 폴더>
//!       <모델 폴더>/model.gguf · tokenizer.json 을 읽고 표준 입력의 요청(한 줄 JSON)마다 한 줄 JSON 으로 답한다.
//!       네트워크를 쓰지 않는다. 표준 입력이 닫히면 끝난다.
//!   moa-complete run <모델 폴더> <프롬프트 파일> [최대 토큰]
//!       시험용: 프롬프트 하나를 돌려 결과와 걸린 시간을 찍는다.
//!
//! serve 규약
//!   시작: 다 읽으면 {"ready":true}, 못 읽으면 {"error":"..."} 를 쓰고 1 로 끝난다.
//!   요청: {"id":양의 정수,"prompt":"...","max_tokens":1..256,"max_lines":1..32}
//!   답:   {"id":n,"text":"...","ms":걸린 밀리초} | {"id":n,"cancelled":true} | {"id":n,"error":"..."}
//!   그만두기: {"id":양의 정수,"cancel":true} — 하던 · 기다리던 요청을 그만둔다(이 줄 자체에는 답하지 않는다).
//!   새 요청이 오면 하던 요청은 그만두고 cancelled 로 답한다(받은 요청마다 답은 꼭 하나).
//!   타자 치는 IDE 를 느리게 하지 않게 윈도우에서는 프로세스 우선순위를 「보통 아래」로 낮춘다.
//!   앞 요청과 프롬프트 앞부분이 같으면 그만큼은 다시 계산하지 않는다(KV 캐시).

use anyhow::{Context, Result, anyhow, bail};
use candle_core::quantized::{GgmlDType, QMatMul, QTensor, gguf_file};
use candle_core::{D, DType, Device, Module, Tensor};
use serde_json::{Value as Json, json};
use std::collections::HashMap;
use std::io::{BufRead, Write};
use std::path::Path;
use std::sync::atomic::{AtomicU64, Ordering};
use std::sync::{Arc, Condvar, Mutex};
use std::time::Instant;
use tokenizers::Tokenizer;

const MODEL_FILE: &str = "model.gguf";
const TOKENIZER_FILE: &str = "tokenizer.json";
const META_PREFIX: &str = "moa.";
/// 프롬프트 + 만든 글의 최대 토큰 수. 넘는 프롬프트는 거절한다(IDE 쪽이 글자 수로 먼저 줄여 보낸다).
const MAX_CONTEXT: usize = 4096;
/// 한 번에 계산하는 프롬프트 토큰 수. 묶음 사이마다 새 요청이 왔는지 본다.
const PREFILL_CHUNK: usize = 128;
/// 프롬프트가 넘칠 때 앞에서 버리는 단위(토큰).
const TRIM_STEP: usize = 512;
const MAX_TOKENS_LIMIT: u64 = 256;
const MAX_LINES_LIMIT: u64 = 32;
/// 요청이 없음을 뜻하는 id. IDE 는 id 를 1 부터 매긴다.
const NO_REQUEST: u64 = 0;
/// Qwen2 어휘에서 이 번호부터는 특수 토큰(<|endoftext|>, <|fim_*|>, <|file_sep|> …)이다. 만들다 나오면 멈춘다.
const FIRST_SPECIAL_TOKEN: u32 = 151643;
/// Q8_0 한 묶음: f16 배율 2바이트 + i8 32개.
const Q8_0_BLOCK: usize = 32;
const Q8_0_BLOCK_BYTES: usize = 34;
/// Q4_K 는 256 개씩 묶는다. 행렬의 안쪽 길이가 이 배수여야 한다(1.5B: 1536 · 8960).
const Q4K_BLOCK: usize = 256;

fn main() {
    let args: Vec<String> = std::env::args().collect();
    let result = match args.get(1).map(String::as_str) {
        Some("convert") if args.len() == 4 => convert(Path::new(&args[2]), Path::new(&args[3])),
        Some("serve") if args.len() == 3 => serve(Path::new(&args[2])),
        Some("run") if args.len() >= 4 => run_once(&args[2..]),
        _ => Err(anyhow!("사용법: moa-complete convert <HF 폴더> <model.gguf> | serve <모델 폴더> | run <모델 폴더> <프롬프트 파일> [최대 토큰]")),
    };
    if let Err(e) = result {
        eprintln!("{e:#}");
        std::process::exit(1);
    }
}

// ---------------------------------------------------------------- 설정

#[derive(Clone, Debug)]
struct Config {
    hidden: usize,
    layers: usize,
    heads: usize,
    kv_heads: usize,
    intermediate: usize,
    vocab: usize,
    rope_theta: f32,
    rms_eps: f32,
}

impl Config {
    fn head_dim(&self) -> usize {
        self.hidden / self.heads
    }

    fn from_hf(json: &Json) -> Result<Self> {
        let num = |k: &str| json[k].as_u64().map(|v| v as usize).with_context(|| format!("config.json 에 {k} 가 없습니다"));
        let float = |k: &str| json[k].as_f64().map(|v| v as f32).with_context(|| format!("config.json 에 {k} 가 없습니다"));
        if json["tie_word_embeddings"].as_bool() != Some(true) {
            bail!("tie_word_embeddings=true 인 모델만 됩니다");
        }
        let c = Config {
            hidden: num("hidden_size")?,
            layers: num("num_hidden_layers")?,
            heads: num("num_attention_heads")?,
            kv_heads: num("num_key_value_heads")?,
            intermediate: num("intermediate_size")?,
            vocab: num("vocab_size")?,
            rope_theta: float("rope_theta")?,
            rms_eps: float("rms_norm_eps")?,
        };
        c.validate()?;
        Ok(c)
    }

    fn validate(&self) -> Result<()> {
        if self.heads == 0 || self.kv_heads == 0 || self.hidden % self.heads != 0 || self.heads % self.kv_heads != 0
            || self.head_dim() % 2 != 0 || self.hidden % Q4K_BLOCK != 0 || self.intermediate % Q4K_BLOCK != 0
        {
            bail!("모델 모양이 맞지 않습니다: {self:?}");
        }
        Ok(())
    }

    fn to_meta(&self) -> Vec<(String, gguf_file::Value)> {
        use gguf_file::Value::{F32, U32};
        vec![
            ("hidden".into(), U32(self.hidden as u32)),
            ("layers".into(), U32(self.layers as u32)),
            ("heads".into(), U32(self.heads as u32)),
            ("kv_heads".into(), U32(self.kv_heads as u32)),
            ("intermediate".into(), U32(self.intermediate as u32)),
            ("vocab".into(), U32(self.vocab as u32)),
            ("rope_theta".into(), F32(self.rope_theta)),
            ("rms_eps".into(), F32(self.rms_eps)),
        ]
    }

    fn from_meta(meta: &HashMap<String, gguf_file::Value>) -> Result<Self> {
        let get = |k: &str| meta.get(&format!("{META_PREFIX}{k}")).with_context(|| format!("model.gguf 에 {META_PREFIX}{k} 가 없습니다"));
        let c = Config {
            hidden: get("hidden")?.to_u32()? as usize,
            layers: get("layers")?.to_u32()? as usize,
            heads: get("heads")?.to_u32()? as usize,
            kv_heads: get("kv_heads")?.to_u32()? as usize,
            intermediate: get("intermediate")?.to_u32()? as usize,
            vocab: get("vocab")?.to_u32()? as usize,
            rope_theta: get("rope_theta")?.to_f32()?,
            rms_eps: get("rms_eps")?.to_f32()?,
        };
        c.validate()?;
        Ok(c)
    }
}

// ---------------------------------------------------------------- 바꾸기(convert)

/// 층 안의 행렬은 Q4_K(4비트), 토큰 묻기(= 마지막 확률 행렬)는 Q8_0, 편향 · 정규화는 f32.
/// 토큰 묻기는 글자 고르기에 바로 쓰여 4비트로 줄이면 글 품질이 가장 많이 떨어진다.
fn tensor_dtype(name: &str) -> GgmlDType {
    if name == "model.embed_tokens.weight" {
        GgmlDType::Q8_0
    } else if name.ends_with("proj.weight") {
        GgmlDType::Q4K
    } else {
        GgmlDType::F32
    }
}

fn convert(hf_dir: &Path, out: &Path) -> Result<()> {
    let config_json: Json = serde_json::from_str(&std::fs::read_to_string(hf_dir.join("config.json")).context("config.json")?)?;
    let config = Config::from_hf(&config_json)?;
    let st = unsafe { candle_core::safetensors::MmapedSafetensors::new(hf_dir.join("model.safetensors")) }.context("model.safetensors")?;
    let mut names: Vec<String> = st.tensors().into_iter().map(|(n, _)| n).collect();
    names.sort();
    let mut tensors = Vec::with_capacity(names.len());
    for name in &names {
        if name == "lm_head.weight" {
            continue; // tie_word_embeddings: embed_tokens 를 함께 쓴다
        }
        let t = st.load(name, &Device::Cpu)?.to_dtype(DType::F32)?;
        let q = QTensor::quantize(&t, tensor_dtype(name))?;
        tensors.push((name.clone(), q));
    }
    let mut meta = config.to_meta();
    meta.push(("source".into(), gguf_file::Value::String(config_json["_name_or_path"].as_str().unwrap_or("").to_string())));
    let meta: Vec<(String, gguf_file::Value)> = meta.into_iter().map(|(k, v)| (format!("{META_PREFIX}{k}"), v)).collect();
    let meta_refs: Vec<(&str, &gguf_file::Value)> = meta.iter().map(|(k, v)| (k.as_str(), v)).collect();
    let tensor_refs: Vec<(&str, &QTensor)> = tensors.iter().map(|(k, v)| (k.as_str(), v)).collect();
    // 다 쓴 뒤에 제 이름으로 바꾼다. 끊기면 반쯤 쓴 파일이 model.gguf 로 남지 않는다.
    let part = out.with_extension("gguf.part");
    let mut file = std::io::BufWriter::new(std::fs::File::create(&part)?);
    gguf_file::write(&mut file, &meta_refs, &tensor_refs)?;
    file.into_inner().map_err(|e| anyhow!("{e}"))?.sync_all()?;
    std::fs::rename(&part, out)?;
    println!("{} 개 텐서를 {} 에 썼습니다", tensor_refs.len(), out.display());
    Ok(())
}

// ---------------------------------------------------------------- 모델

struct Layer {
    q: QMatMul,
    k: QMatMul,
    v: QMatMul,
    o: QMatMul,
    q_bias: Tensor,
    k_bias: Tensor,
    v_bias: Tensor,
    gate: QMatMul,
    up: QMatMul,
    down: QMatMul,
    norm_attn: Tensor,
    norm_mlp: Tensor,
}

struct Model {
    config: Config,
    layers: Vec<Layer>,
    /// 토큰 묻기(embedding) Q8_0 원본 바이트. 줄 하나씩 풀어 쓴다(전부 f32 로 풀면 0.5 GB 가 더 든다).
    embed_bytes: Vec<u8>,
    /// 마지막 확률 계산(tie_word_embeddings 라 embed 와 같은 행렬).
    lm_head: QMatMul,
    norm_final: Tensor,
    cos: Tensor,
    sin: Tensor,
    /// 층마다 (k, v): [1, kv_heads, 길이, head_dim]
    cache: Vec<Option<(Tensor, Tensor)>>,
    /// 캐시에 들어 있는 토큰들. cache 의 길이와 언제나 같다.
    cached: Vec<u32>,
}

impl Model {
    fn load(path: &Path) -> Result<Self> {
        let dev = Device::Cpu;
        let mut file = std::fs::File::open(path).with_context(|| format!("{} 를 열 수 없습니다", path.display()))?;
        let content = gguf_file::Content::read(&mut file)?;
        let config = Config::from_meta(&content.metadata)?;
        let mut q = |name: &str| content.tensor(&mut file, name, &dev).with_context(|| name.to_string());
        let embed = q("model.embed_tokens.weight")?;
        if embed.dtype() != GgmlDType::Q8_0 || embed.shape().dims() != [config.vocab, config.hidden] {
            bail!("embed_tokens 모양이 다릅니다");
        }
        let embed_bytes = embed.data()?.to_vec();
        let lm_head = QMatMul::from_qtensor(embed)?;
        let mut layers = Vec::with_capacity(config.layers);
        for i in 0..config.layers {
            let p = format!("model.layers.{i}");
            let mut mm = |n: &str| -> Result<QMatMul> { Ok(QMatMul::from_qtensor(q(&format!("{p}.{n}.weight"))?)?) };
            let (qp, kp, vp, op) = (mm("self_attn.q_proj")?, mm("self_attn.k_proj")?, mm("self_attn.v_proj")?, mm("self_attn.o_proj")?);
            let (gate, up, down) = (mm("mlp.gate_proj")?, mm("mlp.up_proj")?, mm("mlp.down_proj")?);
            let mut f = |n: &str| -> Result<Tensor> { Ok(q(&format!("{p}.{n}"))?.dequantize(&dev)?) };
            layers.push(Layer {
                q: qp,
                k: kp,
                v: vp,
                o: op,
                q_bias: f("self_attn.q_proj.bias")?,
                k_bias: f("self_attn.k_proj.bias")?,
                v_bias: f("self_attn.v_proj.bias")?,
                gate,
                up,
                down,
                norm_attn: f("input_layernorm.weight")?,
                norm_mlp: f("post_attention_layernorm.weight")?,
            });
        }
        let norm_final = q("model.norm.weight")?.dequantize(&dev)?;
        let half = config.head_dim() / 2;
        let inv: Vec<f32> = (0..half).map(|i| 1.0 / config.rope_theta.powf(2.0 * i as f32 / config.head_dim() as f32)).collect();
        let inv = Tensor::from_vec(inv, (1, half), &dev)?;
        let pos = Tensor::arange(0u32, MAX_CONTEXT as u32, &dev)?.to_dtype(DType::F32)?.reshape((MAX_CONTEXT, 1))?;
        let freqs = pos.broadcast_mul(&inv)?;
        Ok(Model {
            cache: vec![None; config.layers],
            config,
            layers,
            embed_bytes,
            lm_head,
            norm_final,
            cos: freqs.cos()?,
            sin: freqs.sin()?,
            cached: Vec::new(),
        })
    }

    fn embed(&self, tokens: &[u32]) -> Result<Tensor> {
        let h = self.config.hidden;
        let row_bytes = h / Q8_0_BLOCK * Q8_0_BLOCK_BYTES;
        let mut out = Vec::with_capacity(tokens.len() * h);
        for &t in tokens {
            if t as usize >= self.config.vocab {
                bail!("토큰 번호가 어휘 밖입니다: {t}");
            }
            let row = &self.embed_bytes[t as usize * row_bytes..(t as usize + 1) * row_bytes];
            for block in row.chunks_exact(Q8_0_BLOCK_BYTES) {
                let scale = half::f16::from_le_bytes([block[0], block[1]]).to_f32();
                out.extend(block[2..].iter().map(|&b| b as i8 as f32 * scale));
            }
        }
        Ok(Tensor::from_vec(out, (1, tokens.len(), h), &Device::Cpu)?)
    }

    /// 캐시를 앞 keep 토큰만 남기고 자른다.
    fn truncate(&mut self, keep: usize) -> Result<()> {
        if keep >= self.cached.len() {
            return Ok(());
        }
        for slot in self.cache.iter_mut() {
            *slot = match slot.take() {
                Some((k, v)) if keep > 0 => Some((k.narrow(2, 0, keep)?.contiguous()?, v.narrow(2, 0, keep)?.contiguous()?)),
                _ => None,
            };
        }
        self.cached.truncate(keep);
        Ok(())
    }

    /// tokens 를 캐시 뒤에 이어 계산하고, 마지막 토큰 다음에 올 토큰의 점수(logits, [vocab])를 돌려준다.
    fn forward(&mut self, tokens: &[u32]) -> Result<Tensor> {
        let c = &self.config;
        let (seq, offset, hd) = (tokens.len(), self.cached.len(), c.head_dim());
        if offset + seq > MAX_CONTEXT {
            bail!("문맥이 {MAX_CONTEXT} 토큰을 넘습니다");
        }
        let n_rep = c.heads / c.kv_heads;
        let cos = self.cos.narrow(0, offset, seq)?;
        let sin = self.sin.narrow(0, offset, seq)?;
        let mask = if seq > 1 {
            let m: Vec<f32> = (0..seq)
                .flat_map(|i| (0..offset + seq).map(move |j| if j > offset + i { f32::NEG_INFINITY } else { 0.0 }))
                .collect();
            Some(Tensor::from_vec(m, (1, 1, seq, offset + seq), &Device::Cpu)?)
        } else {
            None
        };
        let scale = 1.0 / (hd as f64).sqrt();
        let mut x = self.embed(tokens)?;
        for (layer, slot) in self.layers.iter().zip(self.cache.iter_mut()) {
            let h = candle_nn::ops::rms_norm(&x, &layer.norm_attn, c.rms_eps)?;
            let q = layer.q.forward(&h)?.broadcast_add(&layer.q_bias)?;
            let k = layer.k.forward(&h)?.broadcast_add(&layer.k_bias)?;
            let v = layer.v.forward(&h)?.broadcast_add(&layer.v_bias)?;
            let q = q.reshape((1, seq, c.heads, hd))?.transpose(1, 2)?.contiguous()?;
            let k = k.reshape((1, seq, c.kv_heads, hd))?.transpose(1, 2)?.contiguous()?;
            let v = v.reshape((1, seq, c.kv_heads, hd))?.transpose(1, 2)?.contiguous()?;
            let q = candle_nn::rotary_emb::rope(&q, &cos, &sin)?;
            let k = candle_nn::rotary_emb::rope(&k, &cos, &sin)?;
            let (k, v) = match slot.take() {
                Some((pk, pv)) => (Tensor::cat(&[&pk, &k], 2)?, Tensor::cat(&[&pv, &v], 2)?),
                None => (k, v),
            };
            *slot = Some((k.clone(), v.clone()));
            let total = offset + seq;
            let k = k.unsqueeze(2)?.expand((1, c.kv_heads, n_rep, total, hd))?.reshape((1, c.heads, total, hd))?;
            let v = v.unsqueeze(2)?.expand((1, c.kv_heads, n_rep, total, hd))?.reshape((1, c.heads, total, hd))?;
            let mut att = (q.matmul(&k.t()?)? * scale)?;
            if let Some(m) = &mask {
                att = att.broadcast_add(m)?;
            }
            let att = candle_nn::ops::softmax_last_dim(&att)?;
            let y = att.matmul(&v)?.transpose(1, 2)?.reshape((1, seq, c.hidden))?;
            x = (x + layer.o.forward(&y)?)?;
            let h = candle_nn::ops::rms_norm(&x, &layer.norm_mlp, c.rms_eps)?;
            let g = candle_nn::ops::silu(&layer.gate.forward(&h)?)?;
            let y = layer.down.forward(&(g * layer.up.forward(&h)?)?)?;
            x = (x + y)?;
        }
        self.cached.extend_from_slice(tokens);
        let last = x.narrow(1, seq - 1, 1)?;
        let last = candle_nn::ops::rms_norm(&last, &self.norm_final, c.rms_eps)?;
        Ok(self.lm_head.forward(&last)?.flatten_all()?)
    }
}

// ---------------------------------------------------------------- 글 만들기

struct Request {
    id: u64,
    prompt: String,
    max_tokens: usize,
    max_lines: usize,
}

enum Outcome {
    Done(String),
    Cancelled,
}

/// 프롬프트 앞부분이 캐시와 같은 만큼은 건너뛰고, 그다음부터 계산해 글을 만든다.
/// cancelled() 가 참이 되면 묶음 · 토큰 사이에서 그만둔다(그때까지 계산한 캐시는 남겨 다음 요청이 쓴다).
fn generate(model: &mut Model, tok: &Tokenizer, req: &Request, cancelled: &dyn Fn() -> bool) -> Result<Outcome> {
    let enc = tok.encode(req.prompt.as_str(), false).map_err(|e| anyhow!("토큰 나누기 실패: {e}"))?;
    let mut prompt: Vec<u32> = enc.get_ids().to_vec();
    if prompt.is_empty() {
        return Ok(Outcome::Done(String::new()));
    }
    // 한글 주석이 많으면 글자 수 한도 안이어도 토큰이 넘친다. 앞(다른 파일 문맥)부터 버린다.
    prompt.drain(..front_cut(prompt.len(), req.max_tokens));
    // 마지막 토큰은 늘 다시 계산해야 다음 토큰 점수가 나온다.
    let common = model.cached.iter().zip(&prompt).take_while(|(a, b)| a == b).count().min(prompt.len() - 1);
    model.truncate(common)?;
    let mut logits = None;
    for chunk in prompt[common..].chunks(PREFILL_CHUNK) {
        if cancelled() {
            return Ok(Outcome::Cancelled);
        }
        logits = Some(model.forward(chunk)?);
    }
    let mut logits = logits.context("계산할 토큰이 없습니다")?;
    let mut out: Vec<u32> = Vec::new();
    let mut text = String::new();
    for _ in 0..req.max_tokens {
        if cancelled() {
            return Ok(Outcome::Cancelled);
        }
        let next = logits.argmax(D::Minus1)?.to_scalar::<u32>()?;
        if next >= FIRST_SPECIAL_TOKEN {
            break;
        }
        out.push(next);
        text = tok.decode(&out, false).map_err(|e| anyhow!("글 만들기 실패: {e}"))?;
        if let Some(cut) = line_limit(&text, req.max_lines) {
            text.truncate(cut);
            break;
        }
        logits = model.forward(&[next])?;
    }
    // 바이트 단위 토큰이 글자 가운데서 끊기면 decode 가 U+FFFD 를 남긴다. 그 뒤는 버린다.
    if let Some(bad) = text.find('\u{FFFD}') {
        text.truncate(bad);
    }
    Ok(Outcome::Done(text))
}

/// 프롬프트 len 토큰에 max_tokens 를 더 만들 자리를 남기려면 앞에서 버릴 토큰 수.
/// TRIM_STEP 단위로 올려 버린다. 한 토큰씩 버리면 타자마다 시작이 바뀌어 캐시가 맞지 않는다.
/// shortcut: 커서 앞 글만으로 넘치면 FIM 표시까지 잘린다(파일 전체가 한글일 때), 그런 일이 보이면 IDE 쪽 글자 한도를 토큰 기준으로 바꾼다.
fn front_cut(len: usize, max_tokens: usize) -> usize {
    let limit = MAX_CONTEXT - max_tokens;
    if len <= limit {
        return 0;
    }
    ((len - limit).div_ceil(TRIM_STEP) * TRIM_STEP).min(len - 1)
}

/// text 가 max_lines 줄을 넘었거나 빈 줄(블록 끝)이 나왔으면 자를 자리. 아직이면 None.
/// 첫 줄이 비어 있으면(커서가 줄 끝이고 다음 줄부터 쓰는 경우) 그 줄은 세지 않는다.
fn line_limit(text: &str, max_lines: usize) -> Option<usize> {
    let mut lines = 0;
    let mut start = 0;
    let lead = text.len() - text.trim_start_matches(['\r', '\n']).len();
    for (i, ch) in text.char_indices().skip_while(|(i, _)| *i < lead) {
        if ch != '\n' {
            continue;
        }
        let line = &text[start.max(lead)..i];
        if line.trim().is_empty() && lines > 0 {
            return Some(start.max(lead).saturating_sub(1).max(lead));
        }
        lines += 1;
        if lines >= max_lines {
            return Some(if text[..i].ends_with('\r') { i - 1 } else { i });
        }
        start = i + 1;
    }
    None
}

enum Line {
    Request(Request),
    Cancel(u64),
}

fn parse_line(line: &str) -> Result<Line> {
    let v: Json = serde_json::from_str(line).context("JSON 이 아닙니다")?;
    let id = v["id"].as_u64().filter(|&i| i > 0).context("id 가 없습니다")?;
    if v["cancel"].as_bool() == Some(true) {
        return Ok(Line::Cancel(id));
    }
    let prompt = v["prompt"].as_str().context("prompt 가 없습니다")?.to_string();
    let max_tokens = v["max_tokens"].as_u64().unwrap_or(64).clamp(1, MAX_TOKENS_LIMIT) as usize;
    let max_lines = v["max_lines"].as_u64().unwrap_or(1).clamp(1, MAX_LINES_LIMIT) as usize;
    Ok(Line::Request(Request { id, prompt, max_tokens, max_lines }))
}

#[cfg(windows)]
fn lower_priority() {
    // kernel32 는 Rust 표준 라이브러리가 이미 링크한다.
    const BELOW_NORMAL_PRIORITY_CLASS: u32 = 0x4000;
    unsafe extern "system" {
        fn GetCurrentProcess() -> isize;
        fn SetPriorityClass(process: isize, class: u32) -> i32;
    }
    unsafe {
        SetPriorityClass(GetCurrentProcess(), BELOW_NORMAL_PRIORITY_CLASS);
    }
}

#[cfg(not(windows))]
fn lower_priority() {}

fn load_all(dir: &Path) -> Result<(Model, Tokenizer)> {
    let model = Model::load(&dir.join(MODEL_FILE))?;
    let tok = Tokenizer::from_file(dir.join(TOKENIZER_FILE)).map_err(|e| anyhow!("tokenizer.json 을 읽을 수 없습니다: {e}"))?;
    Ok((model, tok))
}

fn emit(v: Json) {
    let mut out = std::io::stdout().lock();
    // IDE 가 꺼져 파이프가 닫혔으면 쓸 곳이 없다. 다음 읽기에서 입력 끝으로 끝난다.
    let _ = writeln!(out, "{v}").and_then(|_| out.flush());
}

fn serve(dir: &Path) -> Result<()> {
    lower_priority();
    let (mut model, tok) = match load_all(dir) {
        Ok(v) => v,
        Err(e) => {
            emit(json!({"error": format!("{e:#}")}));
            return Err(e);
        }
    };
    emit(json!({"ready": true}));
    // 읽는 스레드는 가장 새 요청만 남긴다. 밀려난 요청은 바로 cancelled 로 답한다.
    let latest = Arc::new(AtomicU64::new(NO_REQUEST));
    let pending: Arc<(Mutex<(Option<Request>, bool)>, Condvar)> = Arc::new((Mutex::new((None, false)), Condvar::new()));
    {
        let (latest, pending) = (latest.clone(), pending.clone());
        std::thread::spawn(move || {
            for line in std::io::stdin().lock().lines() {
                let Ok(line) = line else { break };
                if line.trim().is_empty() {
                    continue;
                }
                match parse_line(&line) {
                    Ok(Line::Cancel(id)) => {
                        // 그만둘 요청이 가장 새 요청일 때만 계산 중인 것을 멈춘다(NO_REQUEST 는 어느 요청과도 다르다).
                        // 이미 밀려난 요청의 그만두기가 늦게 와도 그 뒤 새 요청은 건드리지 않는다.
                        let _ = latest.compare_exchange(id, NO_REQUEST, Ordering::SeqCst, Ordering::SeqCst);
                        let (lock, _) = &*pending;
                        let mut slot = lock.lock().unwrap();
                        if slot.0.as_ref().is_some_and(|r| r.id == id) {
                            slot.0 = None;
                            emit(json!({"id": id, "cancelled": true}));
                        }
                    }
                    Ok(Line::Request(req)) => {
                        latest.store(req.id, Ordering::SeqCst);
                        let (lock, cv) = &*pending;
                        let mut slot = lock.lock().unwrap();
                        if let Some(old) = slot.0.replace(req) {
                            emit(json!({"id": old.id, "cancelled": true}));
                        }
                        cv.notify_one();
                    }
                    Err(e) => {
                        let id = serde_json::from_str::<Json>(&line).ok().and_then(|v| v["id"].as_u64()).unwrap_or(0);
                        emit(json!({"id": id, "error": format!("{e:#}")}));
                    }
                }
            }
            let (lock, cv) = &*pending;
            lock.lock().unwrap().1 = true;
            cv.notify_one();
        });
    }
    loop {
        let req = {
            let (lock, cv) = &*pending;
            let mut slot = cv.wait_while(lock.lock().unwrap(), |s| s.0.is_none() && !s.1).unwrap();
            match slot.0.take() {
                Some(r) => r,
                None => return Ok(()), // 입력이 닫힘
            }
        };
        let started = Instant::now();
        let id = req.id;
        let cancelled = || latest.load(Ordering::SeqCst) != id;
        match generate(&mut model, &tok, &req, &cancelled) {
            Ok(Outcome::Done(text)) => emit(json!({"id": id, "text": text, "ms": started.elapsed().as_millis() as u64})),
            Ok(Outcome::Cancelled) => emit(json!({"id": id, "cancelled": true})),
            Err(e) => {
                // 계산 중 실패하면 캐시가 반쯤 바뀌었을 수 있다. 비우고 다음 요청은 처음부터 한다.
                let _ = model.truncate(0);
                emit(json!({"id": id, "error": format!("{e:#}")}));
            }
        }
    }
}

fn run_once(args: &[String]) -> Result<()> {
    let started = Instant::now();
    let (mut model, tok) = load_all(Path::new(&args[0]))?;
    eprintln!("읽기 {} ms", started.elapsed().as_millis());
    let prompt = std::fs::read_to_string(&args[1])?;
    let max_tokens = args.get(2).map(|s| s.parse()).transpose()?.unwrap_or(64);
    for round in 0..2 {
        let started = Instant::now();
        let req = Request { id: 1, prompt: prompt.clone(), max_tokens, max_lines: 8 };
        if let Outcome::Done(text) = generate(&mut model, &tok, &req, &|| false)? {
            println!("--- {round}회 {} ms (캐시 {} 토큰)\n{text}", started.elapsed().as_millis(), model.cached.len());
        }
    }
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn line_limit_cases() {
        assert_eq!(line_limit("abc", 1), None);
        assert_eq!(line_limit("abc\ndef", 1), Some(3));
        assert_eq!(line_limit("abc\r\ndef", 1), Some(3));
        assert_eq!(line_limit("\n    foo();\n", 1), Some(11));
        assert_eq!(line_limit("a\nb\nc\n", 2), Some(3));
        assert_eq!(line_limit("a\nb\n\nc", 8), Some(3));
        assert_eq!(line_limit("a\n", 8), None);
    }

    #[test]
    fn front_cut_cases() {
        assert_eq!(front_cut(100, 48), 0);
        assert_eq!(front_cut(MAX_CONTEXT - 48, 48), 0);
        assert_eq!(front_cut(MAX_CONTEXT - 47, 48), TRIM_STEP);
        assert_eq!(front_cut(MAX_CONTEXT - 48 + TRIM_STEP, 48), TRIM_STEP);
        assert_eq!(front_cut(MAX_CONTEXT - 48 + TRIM_STEP + 1, 48), 2 * TRIM_STEP);
    }

    #[test]
    fn parse_line_cases() {
        let Ok(Line::Request(r)) = parse_line(r#"{"id":3,"prompt":"x","max_tokens":9999,"max_lines":0}"#) else { panic!() };
        assert_eq!((r.id, r.max_tokens, r.max_lines), (3, MAX_TOKENS_LIMIT as usize, 1));
        assert!(matches!(parse_line(r#"{"id":4,"cancel":true}"#), Ok(Line::Cancel(4))));
        assert!(parse_line(r#"{"id":0,"prompt":"x"}"#).is_err());
        assert!(parse_line(r#"{"id":1}"#).is_err());
        assert!(parse_line("nope").is_err());
    }
}
