#!/usr/bin/env python3
"""IntelliJ 에 없는 TextMate 색칠 번들(이 폴더의 vue · svelte · astro · sass · stylus · graphql)을 소스의 내장 번들 폴더에 넣는다.

사용법: python kit\\textmate-bundles\\apply_textmate_bundles.py <intellij-community 폴더>
내장 번들 폴더는 통째로 설치본에 들어간다. 여러 번 돌려도 된다.
"""
import shutil
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
TARGET = "plugins/textmate/lib/bundles"


def bundles():
    return sorted(p.parent for p in HERE.glob("*/package.json"))


def applied(root):
    """우리 번들의 파일이 모두 root 의 내장 번들 폴더에 같은 내용으로 있는지."""
    files = [f for b in bundles() for f in b.rglob("*") if f.is_file()]
    return bool(files) and all((root / TARGET / f.relative_to(HERE)).is_file()
                               and (root / TARGET / f.relative_to(HERE)).read_bytes() == f.read_bytes() for f in files)


def main():
    if len(sys.argv) != 2:
        raise SystemExit(__doc__)
    root = Path(sys.argv[1])
    # IntelliJ 판이 올라 번들 자리가 옮겨지면 엉뚱한 곳에 넣지 않고 멈춘다.
    if not (root / TARGET).is_dir():
        raise SystemExit(f"TextMate 내장 번들 폴더가 없습니다: {root / TARGET}")
    for bundle in bundles():
        shutil.copytree(bundle, root / TARGET / bundle.name, dirs_exist_ok=True)
    print("TextMate 번들 넣음: " + " · ".join(b.name for b in bundles()))


if __name__ == "__main__":
    main()
