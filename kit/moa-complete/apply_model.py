#!/usr/bin/env python3
"""설치본에 넣을 Moa 코드 완성 모델을 bundled-plugins/moa-complete/model 에 만든다.

사용법: python kit\\moa-complete\\apply_model.py

하는 일
  1. Hugging Face 의 Qwen2.5-Coder-1.5B(Apache-2.0) 원본을 정해 둔 판(REVISION)으로 tmpjars\\moa-complete-1.5b 에 받는다.
     파일마다 SHA-256 을 확인한다(FILES). 이미 받아 둔 파일이 맞으면 다시 받지 않는다.
  2. 계산기(bundled-plugins\\moa-complete\\bin\\moa-complete.exe, EXE_SHA256 확인)의 convert 로 model.gguf(층 행렬 4비트)를 만든다.
  3. model.gguf · tokenizer.json · LICENSE 를 임시 폴더에 모은 뒤 model 폴더와 바꾼다. 판 표시 파일(MARKER)은 맨 끝에 쓴다.
같은 판이 이미 들어 있으면(MARKER 가 맞음) 아무것도 하지 않는다. 하나라도 실패하면 model 폴더를 바꾸지 않고 멈춘다.
계산기 exe 는 kit\\moa-complete\\engine(Rust) 에서 만들어 저장소에 넣는다(방법은 engine\\README.md). exe 를 바꾸면 EXE_SHA256 도 바꾼다.
"""
import hashlib
import os
import shutil
import subprocess
import sys
import tempfile
import urllib.request
from pathlib import Path

KIT = Path(__file__).resolve().parents[1]
ROOT = KIT.parent
PLUGIN = ROOT / "bundled-plugins" / "moa-complete"
EXE = PLUGIN / "bin" / "moa-complete.exe"
TARGET = PLUGIN / "model"
DOWNLOAD = ROOT / "tmpjars" / "moa-complete-1.5b"
MARKER = "moa-model-version.txt"
REPO = "Qwen/Qwen2.5-Coder-1.5B"
REVISION = "df3ce67c0e24480f20468b6ef2894622d69eb73b"
URL = f"https://huggingface.co/{REPO}/resolve/{REVISION}/{{name}}"
# 파일 이름 → SHA-256. model.safetensors 는 약 3 GB 다.
FILES = {
    "config.json": "984abd4b3f21edb957012c7dc4352c462b08e15ffe8384b6d55990885e9dcc9a",
    "tokenizer.json": "c0382117ea329cdf097041132f6d735924b697924d6f6fc3945713e96ce87539",
    "LICENSE": "832dd9e00a68dd83b3c3fb9f5588dad7dcf337a0db50f7d9483f310cd292e92e",
    "model.safetensors": "535485b26038ac24f4e8a86e1a73ed417d8992e3192f6305b7fcc4fb92efa210",
}
# convert 가 바꾸는 방법(층 행렬 Q4_K · 토큰 묻기 Q8_0)이 바뀌면 EXE_SHA256 이 바뀌어 다시 만든다.
EXE_SHA256 = "5278537d9518765c63978aa30a36f243f0e0b8ca5c86fe9dfdbf84333dae0452"
COPY_FILES = ("tokenizer.json", "LICENSE")
DOWNLOAD_TIMEOUT_SEC = 600
CHUNK = 1 << 20


def sha256(path):
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for block in iter(lambda: f.read(CHUNK), b""):
            h.update(block)
    return h.hexdigest()


def version_text():
    return f"{REPO}@{REVISION} exe {EXE_SHA256}\n"


def fetch(name, expected):
    """DOWNLOAD/name 을 받아 SHA-256 을 확인한다. 이미 맞는 파일이 있으면 그대로 쓴다."""
    path = DOWNLOAD / name
    if path.is_file() and sha256(path) == expected:
        return path
    DOWNLOAD.mkdir(parents=True, exist_ok=True)
    part = path.with_name(name + ".part")
    url = URL.format(name=name)
    print(f"받는 중: {url}")
    try:
        with urllib.request.urlopen(url, timeout=DOWNLOAD_TIMEOUT_SEC) as response, part.open("wb") as out:
            shutil.copyfileobj(response, out, CHUNK)
    except OSError as e:
        part.unlink(missing_ok=True)
        sys.exit(f"아무것도 바꾸지 않았습니다. 받지 못했습니다: {url}\n{e}")
    actual = sha256(part)
    if actual != expected:
        part.unlink()
        sys.exit(f"아무것도 바꾸지 않았습니다. SHA-256 이 다릅니다: {name}\n기대 {expected}\n실제 {actual}")
    os.replace(part, path)
    return path


def main():
    if not EXE.is_file():
        sys.exit(f"아무것도 바꾸지 않았습니다. 계산기가 없습니다: {EXE}")
    actual = sha256(EXE)
    if actual != EXE_SHA256:
        sys.exit(f"아무것도 바꾸지 않았습니다. 계산기 SHA-256 이 다릅니다: {EXE}\n기대 {EXE_SHA256}\n실제 {actual}")
    marker = TARGET / MARKER
    if marker.is_file() and marker.read_text(encoding="utf-8") == version_text():
        print(f"이미 들어 있습니다: {TARGET}")
        return
    for name, expected in FILES.items():
        fetch(name, expected)
    PLUGIN.mkdir(parents=True, exist_ok=True)
    # 강제로 끊긴 지난 실행의 임시 폴더가 남으면 설치본에 1 GB 가 더 들어간다.
    for stale in PLUGIN.glob("moa-model-*"):
        shutil.rmtree(stale, ignore_errors=True)
    work = Path(tempfile.mkdtemp(prefix="moa-model-", dir=PLUGIN))
    try:
        p = subprocess.run([str(EXE), "convert", str(DOWNLOAD), str(work / "model.gguf")],
                           stdout=subprocess.PIPE, stderr=subprocess.STDOUT, encoding="utf-8", errors="replace")
        if p.returncode != 0:
            sys.exit(f"아무것도 바꾸지 않았습니다. 모델 바꾸기 실패:\n{p.stdout}")
        for name in COPY_FILES:
            shutil.copy2(DOWNLOAD / name, work / name)
        old = TARGET.with_name(TARGET.name + ".old")
        shutil.rmtree(old, ignore_errors=True)
        if TARGET.exists():
            os.replace(TARGET, old)
        os.replace(work, TARGET)
        shutil.rmtree(old, ignore_errors=True)
        (TARGET / MARKER).write_text(version_text(), encoding="utf-8")
    finally:
        shutil.rmtree(work, ignore_errors=True)
    size = sum(f.stat().st_size for f in TARGET.iterdir())
    print(f"넣음: {TARGET} ({size / 1e6:.0f} MB)")


if __name__ == "__main__":
    main()
