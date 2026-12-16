# kit/ai-tool — 회사 PC 용 AI 쿼리 도우미 묶음

Moa 설치본에는 넣지 않는다(엔진 · 모델이 수 GB). 자료 폴더 `intellij-plugins` 에 zip 으로 나눠 올리고, 사용자가 회사 PC 의 `C:\moa-ai` 에 푼다.
사용법은 `files/사용법.md`(zip 안에도 같은 글).

## 프로그램 코드

엔진 · 대화 · 프로그램 화면은 ei-db 플러그인 안에 있다(Moa 와 같이 빌드된다).

- `ei.db.ai` — `AiEngine`(엔진 켜기 · 끄기, 빈 포트, 메모리 어림, CUDA → CPU), `AiChat`(OpenAI 모양 스트림, 멈춤), `AiPrompt`(질문 · 예제 고르기 · 이름 짝 바꾸기), `AiImages`, `Json`. 점검 `kit/ei-db/test/ei/db/ai/AiCheck.java`
- `ei.db.ai.app` — 따로 띄우는 프로그램 `AiApp`(Moa 의 jbr + `plugins\ei-db\lib\*` 로 돈다. IntelliJ 클래스를 쓰지 않는다), `Connections`(조회 전용 접속, 비밀번호 저장 안 함), `Parts`(모델 조각 합치기 · SHA-256 확인)
- `ei.db.ai.ide.AiChatWindow` — Moa 「AI 대화」 도구 창

## zip 안 모양 (`C:\moa-ai`)

```
moa-ai.bat            프로그램 실행(조각이 있으면 먼저 합침). Java 는 Moa(또는 moa-path.txt 의 설치 폴더) jbr
lib\ei-db.jar         클라우드에서 컴파일한 ei-db jar(없으면 Moa 의 plugins\ei-db\lib 를 씀)
check.bat             0단계 점검(모델 없이), check\EngineCheck.class
사용법.md
drivers\              ojdbc11 23.26.4.0.0 · postgresql 42.7.15 · mysql-connector-j 26.10.0 (Maven Central, sha1 확인)
engine\cpu\           llama-server.exe + DLL (CPU 만)
engine\cuda\          llama-server.exe + DLL + ggml-cuda.dll · CUDA 12.4 런타임 · cuBLAS · MSVC 런타임 (llama.cpp b13385 공식 배포본)
models\               Qwen3.5-9B-Q4_K_M.gguf(.001~.012 + .sha256), mmproj-Qwen3.5-9B-F16.gguf(.001~.002 + .sha256)
```

## 엔진 만드는 법 (2026-12-17, llama.cpp 공식 윈도우 배포본)

처음(2026-12-16)에는 mingw 로 직접 교차 빌드했지만 윈도우에서 `llama-server.exe --version` 이 오류 창도 없이 멈춰 버렸다. 공식 배포본(MSVC 빌드)으로 바꿨다.

1. GitHub `ggml-org/llama.cpp` 릴리스 `b13385` 의 `llama-b13385-bin-win-cuda-12.4-x64.zip`(sha256 `f2cf227a…02f567b7`)와
   `cudart-llama-bin-win-cuda-12.4-x64.zip`(sha256 `8c79a9b2…bb49b5`).
2. `engine\cpu`: `llama-server.exe`, `llama-server-impl.dll`, `llama-common.dll`, `llama.dll`, `mtmd.dll`, `ggml.dll`, `ggml-base.dll`, `libomp.dll`, `ggml-cpu-*.dll`(CPU 종류별 13개, 엔진이 맞는 것을 고름), `LICENSE-LLVM-OpenMP`.
   `engine\cuda`: 같은 것 + `ggml-cuda.dll` · `cudart64_12.dll` · `cublas64_12.dll` · `cublasLt64_12.dll`. `ggml-rpc` 와 다른 도구 exe 는 뺀다.
3. MSVC 런타임 `msvcp140` · `vcruntime140` · `vcruntime140_1` 은 conda-forge `vc14_runtime` 14.52 것을 두 폴더에 같이 둔다(PC 에 Visual C++ 재배포 패키지가 없어도 뜨게).
4. 가져오는 DLL 은 `objdump -p` 로 따라가 윈도우 기본 DLL · `nvcuda.dll`(그래픽 드라이버) 말고는 모두 폴더에 있음을 확인했다.
5. 모델: Hugging Face `unsloth/Qwen3.5-9B-GGUF` 의 `Qwen3.5-9B-Q4_K_M.gguf`(sha256 `03b74727…52b7e8`)와 `mmproj-F16.gguf`(sha256 `f70dc350…ae029f`, `mmproj-Qwen3.5-9B-F16.gguf` 로 이름 바꿈).

같은 판(b13385)의 리눅스 `llama-server` 로 아래 인자 그대로 띄워 실제 모델 답 · 「깊게 생각」(`reasoning_content`)을 확인했다. 윈도우 exe 는 클라우드에서 돌려 보지 못했다 — 0단계 `check.bat` 결과로 확인한다.

엔진 인자: `-c 65536 -ctk q8_0 -ctv q8_0 -np 1 --cache-ram 1024 --jinja --no-webui -a moa`, CPU 는 `-ngl 0`, 그림 읽기 파일이 있으면 `--mmproj … --no-mmproj-offload`. 포트는 켤 때마다 운영체제가 준 빈 포트(127.0.0.1).
