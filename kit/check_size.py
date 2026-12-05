#!/usr/bin/env python3
"""설치 파일이 GitHub 릴리스 파일 한도(2 GiB)보다 작은지 본다. build-windows.bat 이 릴리스로 올리기 전에 부른다.

사용법: python kit\\check_size.py <설치 파일>
작으면 크기를 찍고 0, 한도 이상이거나 파일이 없으면 까닭을 찍고 1 로 끝난다.
"""
import sys
from pathlib import Path

# GitHub 릴리스에 올릴 수 있는 파일 하나의 최대 크기(2 GiB 미만).
GITHUB_ASSET_LIMIT = 2 * 1024 ** 3
# 한도에 가까워지면 미리 알린다.
WARN_RATIO = 0.9


def main():
    if len(sys.argv) != 2:
        sys.exit("사용법: python kit\\check_size.py <설치 파일>")
    path = Path(sys.argv[1])
    if not path.is_file():
        sys.exit(f"설치 파일이 없습니다: {path}")
    size = path.stat().st_size
    print(f"설치 파일 크기: {size / 1e6:,.0f} MB (GitHub 한도 {GITHUB_ASSET_LIMIT / 1e6:,.0f} MB)")
    if size >= GITHUB_ASSET_LIMIT:
        sys.exit("설치 파일이 GitHub 릴리스 한도를 넘어 올리지 않습니다. 설치 파일은 release 폴더에 있습니다.")
    if size >= GITHUB_ASSET_LIMIT * WARN_RATIO:
        print("주의: 한도의 90% 를 넘었습니다. 더 넣으면 릴리스로 올리지 못합니다.")


if __name__ == "__main__":
    main()
