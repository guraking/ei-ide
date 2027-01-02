# kit/ai-tool — 회사 PC 용 AI 쿼리 도우미 묶음

Moa 설치본에는 넣지 않는다(엔진 · 모델이 수 GB). 자료 폴더 `intellij-plugins` 에 zip 으로 나눠 올리고, 사용자가 회사 PC 의 `C:\moa-ai` 에 푼다.
사용법은 `files/사용법.md`(zip 안에도 같은 글).

## 프로그램 코드

엔진 · 대화 · 프로그램 화면은 ei-db 플러그인 안에 있다(Moa 와 같이 빌드된다).

- `ei.db.ai` — `AiEngine`(엔진 켜기 · 끄기, 빈 포트, 메모리 어림, CUDA → CPU), `AiChat`(OpenAI 모양 스트림, 멈춤), `AiPrompt`(질문 · 예제 고르기 · 이름 짝 바꾸기), `AiImages`, `Json`. 점검 `kit/ei-db/test/ei/db/ai/AiCheck.java`
- `ei.db.ai.app` — 따로 띄우는 프로그램 `AiWeb`(127.0.0.1 에만 뜨는 작은 서버 + 브라우저 화면 `resources/ei/db/ai/web`, 켤 때마다 새 열쇠) · 예전 자바 창 `AiApp`(Moa 의 jbr + `plugins\ei-db\lib\*` 로 돈다. IntelliJ 클래스를 쓰지 않는다), `Connections`(조회 전용 접속, 비밀번호 저장 안 함), `Parts`(모델 조각 합치기 · SHA-256 확인)
- `ei.db.ai.ide.AiChatWindow` — Moa 「AI 대화」 도구 창

## zip 안 모양 (`C:\moa-ai`)

```
moa-ai.bat            프로그램 실행(조각이 있으면 먼저 합침) → 브라우저 화면(AiWeb, Edge 앱 창). Java 는 Moa(또는 moa-path.txt 의 설치 폴더) jbr
moa-ai-창.bat         예전 자바 창(AiApp). 브라우저 화면이 안 열릴 때
lib\ei-db.jar         클라우드에서 컴파일한 ei-db jar(없으면 Moa 의 plugins\ei-db\lib 를 씀)
lib\flatlaf-3.8.jar   화면 모양 라이브러리 FlatLaf 3.8(Apache 2.0, Maven Central, SHA-1 5e06f19b28ef1fa1543fa99ac632903aa2cede6b). 없으면 윈도우 기본 모양. 창틀 DLL 은 쓰지 않음(flatlaf.useNativeLibrary=false)
check.bat             0단계 점검(모델 없이), check\EngineCheck.class
사용법.md
drivers\              ojdbc11 23.26.4.0.0 · postgresql 42.7.15 · mysql-connector-j 26.10.0 (Maven Central, sha1 확인)
engine\cpu\           llama-server.exe + DLL (CPU 만, Ollama 서명 파일)
engine\cuda\          llama-server.exe + DLL + ggml-cuda.dll · CUDA 12 런타임 · cuBLAS · MSVC 런타임 (Ollama 서명 파일, 큰 것은 .001 조각)
models\               Qwen3.5-9B-Q4_K_M.gguf(.001~.012 + .sha256), mmproj-Qwen3.5-9B-F16.gguf(.001~.002 + .sha256)
```

## 엔진 만드는 법 (2026-12-17, Ollama 윈도우 배포본 안의 llama-server)

회사 PC 의 애플리케이션 제어 정책(오류 4551)이 서명 없는 exe · DLL 을 모두 막는다(llama.cpp 공식 배포본도 서명 없음). NVIDIA · Microsoft · Ollama 서명은 통과한다.
Ollama 윈도우 배포본은 exe · DLL 이 모두 「Ollama Inc.」(EV) 서명이고 안에 `llama-server.exe` 가 들어 있어 그것을 쓴다(파일을 고치면 서명이 깨지므로 그대로 복사만).

1. GitHub `ollama/ollama` 릴리스 `v0.40.23` 의 `ollama-windows-amd64.zip`(sha256 `c43626a8…02af8358`).
2. `engine\cpu`: `lib\ollama` 의 `llama-server.exe`, `libllama-server-impl.dll`, `libllama-common.dll`, `libllama.dll`, `libmtmd.dll`, `ggml.dll`, `ggml-base.dll`, `ggml-cpu-*.dll`(13개), `libomp.dll`, `libc++.dll`, `libunwind.dll`.
   `engine\cuda`: 같은 것 + `lib\ollama\cuda_v12` 의 `ggml-cuda.dll` · `cudart64_12.dll` · `cublas64_12.dll` · `cublasLt64_12.dll` · `msvcp140.dll` · `vcruntime140.dll` · `vcruntime140_1.dll`.
3. `ggml-cuda.dll`(525 MB) · `cublasLt64_12.dll`(692 MB)은 자료 폴더 한 파일 한도 때문에 `.001` · `.002` 로 나누고 `.sha256` 을 같이 둔다. `moa-ai.bat` · `check.bat` 가 처음 실행 때 `ei.db.ai.app.Parts` 로 합친다(옛 같은 이름 파일은 바꿈).
4. 가져오는 DLL 은 `objdump -p` 로 따라가 윈도우 기본 DLL · `nvcuda.dll`(그래픽 드라이버) 말고는 모두 폴더에 있음을 확인했다. 엔진 인자(`--cache-ram` · `--no-webui` · `--no-mmproj-offload` · `-ctk`)와 qwen35 구조가 들어 있음도 문자열로 확인했다.
5. 모델: Hugging Face `unsloth/Qwen3.5-9B-GGUF` 의 `Qwen3.5-9B-Q4_K_M.gguf`(sha256 `03b74727…52b7e8`)와 `mmproj-F16.gguf`(sha256 `f70dc350…ae029f`, `mmproj-Qwen3.5-9B-F16.gguf` 로 이름 바꿈).

회사 PC 에서 이 `llama-server.exe --version`(CPU)이 통과했다(2026-12-17). 그래픽 카드 쪽 · 실제 대화는 회사 PC 에서 아직 못 봤다.

엔진 인자: `-c 65536 -ctk q8_0 -ctv q8_0 -np 1 --cache-ram 1024 --jinja --no-webui -a moa`, CPU 는 `-ngl 0`, 그래픽 카드가 둘 이상이면 쓸 카드를 환경값 `CUDA_VISIBLE_DEVICES`(카드 uuid, `ei.db.ai.AiGpus` 가 `~/.moa-ai/gpu.txt` 를 보고 고름)로, 그림 읽기 파일이 있으면 `--mmproj … --no-mmproj-offload`, 그림 읽기를 남는 카드에 올릴 때는 `--device CUDA0 … --mmproj-device CUDAn`, 카드로 올린 모델의 사본을 PC 메모리에 남기지 않게 환경값 `LLAMA_ARG_LOAD_MODE=none`(남은 메모리가 모자라면 안 줌). 카드가 둘이면 남는 카드에 작은 모델로 엔진을 하나 더 켠다(`AiEngine.helper`, `-c 32768 --cache-ram 0`, 기록 `helper.txt` · `engine-helper.log`). 보조 모델 `dflash-….gguf` 가 있고 자리가 되면 `-md … --spec-type draft-dflash,ngram-mod --spec-draft-n-max 7`(엔진이 `ngram-mod` 를 모르면 빼고 다시 켠다. RTX 4080 · Muse Glimmer 1.5 30B IQ3_XXS 로 잰 초당 토큰: `draft-dflash` 15 는 코드 106 · 생각 61, 지금 값은 129 · 80), 남는 카드에 올릴 때는 `--device CUDA0 … --spec-draft-device CUDAn`(`AiEngine.start` 가 고름, 엔진 0.40.25 에서 확인), 큰 모델을 카드 둘 이상에 나눠 올릴 때는 `--spec-draft-device CUDA0`(메모리가 가장 큰 카드). 나뉜 모델의 둘째 파일 대신 ngram 파일이 있으면 `--ple …`. 포트는 켤 때마다 운영체제가 준 빈 포트(127.0.0.1).
