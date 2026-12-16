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
engine\cuda\          llama-server.exe + DLL + ggml-cuda.dll · CUDA 12.4 런타임 · cuBLAS · MSVC 런타임
models\               Qwen3.5-9B-Q4_K_M.gguf(.001~.012 + .sha256), mmproj-Qwen3.5-9B-F16.gguf(.001~.002 + .sha256)
```

## 엔진 만드는 법 (2026-12-16, 클라우드 리눅스에서 교차 빌드)

GitHub 의 llama.cpp 릴리스 파일은 클라우드에서 받을 수 없어 직접 빌드했다.

1. llama.cpp `815a2a5915f22ce6a760c676389c5dfe8535c08f`(LLamaSharp 0.30.0 이 쓰는 판, Qwen3.5 를 읽음).
   `ggml/src/ggml-cpu/ggml-cpu.c` 의 `#if _WIN32_WINNT >= 0x0602`(스레드 전력 조절) 한 줄을 `#if 0` 으로(mingw 헤더에 없음).
2. mingw-w64 13 posix 로 교차 빌드: `BUILD_SHARED_LIBS=ON`, `GGML_NATIVE=OFF`, `GGML_AVX2/FMA/F16C=ON`(AVX-512 끔), `GGML_OPENMP=OFF`,
   링크 `-static-libgcc -static-libstdc++`(공유 라이브러리는 `-Xlinker --exclude-libs=libgcc.a:libgcc_eh.a:libstdc++.a`), `libwinpthread-1.dll` 은 같이 둔다.
   결과 `llama-server.exe`, `libllama*.dll`, `libmtmd.dll`, `ggml*.dll` → `engine\cpu`.
3. CUDA: NuGet `LLamaSharp.Backend.Cuda12.Windows` 0.30.0(sha256 `e5d9448b…6fd48a`)의 `ggml-cuda.dll` 만 쓴다(MSVC 빌드, ggml-base 함수 41개만 부름 — 우리 ggml-base 가 모두 내보냄).
   `ggml.dll` 만 다시 링크: `ggml-backend-reg.cpp` 를 `-DGGML_USE_CUDA` 로 다시 컴파일하고, `ggml-cuda.dll` 내보내기로 `dlltool` 가져오기 라이브러리를 만들어 붙인다.
4. 런타임(PyPI 휠): `nvidia-cuda-runtime-cu12` 12.4.127(`cudart64_12.dll`), `nvidia-cublas-cu12` 12.4.5.8(`cublas64_12.dll` · `cublasLt64_12.dll`), `msvc-runtime` 14.44.35112(`msvcp140` · `vcruntime140` · `vcruntime140_1`).
5. 모델: Hugging Face `unsloth/Qwen3.5-9B-GGUF` 의 `Qwen3.5-9B-Q4_K_M.gguf`(sha256 `03b74727…52b7e8`)와 `mmproj-F16.gguf`(sha256 `f70dc350…ae029f`, `mmproj-Qwen3.5-9B-F16.gguf` 로 이름 바꿈).

같은 판의 리눅스 `llama-server` 로 실제 모델 대화 · 그림 · 멈춤을 시험했다. 윈도우 exe 는 클라우드에서 돌려 보지 못했다(wine 이 깨짐) — 0단계 `check.bat` 결과로 확인한다.

엔진 인자: `-c 65536 -ctk q8_0 -ctv q8_0 -np 1 --cache-ram 1024 --jinja --no-webui -a moa`, CPU 는 `-ngl 0`, 그림 읽기 파일이 있으면 `--mmproj … --no-mmproj-offload`. 포트는 켤 때마다 운영체제가 준 빈 포트(127.0.0.1).
