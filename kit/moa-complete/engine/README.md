# Moa 코드 완성 계산기 (moa-complete.exe)

Qwen2.5-Coder-1.5B 를 CPU 로 돌려 커서 자리에 들어갈 글을 만드는 Rust 프로그램. 네트워크를 쓰지 않고 표준 입출력으로만 말한다.
만든 exe 는 `bundled-plugins/moa-complete/bin/moa-complete.exe` 로 저장소에 넣는다(시스템 DLL 만 씀, 윈도우 x86-64-v3 = AVX2 이상).

## 명령
- `moa-complete convert <HF 폴더> <model.gguf>`: 원본(safetensors)을 층 행렬 Q4_K · 토큰 묻기 Q8_0 GGUF 로 바꾼다(`apply_model.py` 가 부름).
- `moa-complete serve <모델 폴더>`: `model.gguf` · `tokenizer.json` 을 읽고 `{"ready":true}` 를 쓴 뒤 한 줄에 JSON 하나씩 주고받는다.
  - 요청 `{"id":1,"prompt":"…","max_tokens":48,"max_lines":1}` → 답 `{"id":1,"text":"…","ms":210}`
  - 그만두기 `{"id":1,"cancel":true}` → `{"id":1,"cancelled":true}`. 새 요청이 오면 계산 중인 앞 요청은 `cancelled` 로 끝난다.
  - 실패 `{"id":1,"error":"…"}`, 읽기 실패 `{"error":"…"}` 뒤 끝남. 입력이 닫히면 끝난다.
- `moa-complete run <모델 폴더> <프롬프트 파일> [최대 토큰]`: 시험용. 같은 프롬프트를 두 번 돌려 캐시 효과를 보인다.

## 만들기 (리눅스에서 윈도우용)
```
rustup target add x86_64-pc-windows-gnu   # mingw-w64 필요
cargo test --release
cargo build --release --target x86_64-pc-windows-gnu
```
exe 를 바꾸면 `kit/moa-complete/apply_model.py` 의 `EXE_SHA256` 도 바꾼다(모델을 다시 만든다).
