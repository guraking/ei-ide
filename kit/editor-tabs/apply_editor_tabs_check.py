#!/usr/bin/env python3
"""apply_editor_tabs 자체 점검: 모두 고침, 두 번째는 그대로, 원문이 하나라도 없거나 둘이면 아무 파일도 안 바꿈."""
import contextlib
import io
import tempfile
from pathlib import Path

import apply_editor_tabs as t
import patchlib


def write(root, skip=None, twice=None):
    texts = {}
    for i, (rel, old, _) in enumerate(t.EDITS):
        texts.setdefault(rel, []).append("" if i == skip else old * (2 if i == twice else 1))
    for rel, parts in texts.items():
        (root / rel).parent.mkdir(parents=True, exist_ok=True)
        (root / rel).write_text("//--\n".join(parts), encoding="utf-8", newline="\n")


def read(root):
    return {rel: (root / rel).read_text(encoding="utf-8") for rel, _, _ in t.EDITS}


def apply(root):
    with contextlib.redirect_stdout(io.StringIO()):
        return patchlib.apply_edits(root, t.EDITS, backup=False)


with tempfile.TemporaryDirectory() as tmp:
    root = Path(tmp)
    write(root)
    assert sorted(apply(root)) == sorted({rel for rel, _, _ in t.EDITS})
    fixed = read(root)
    for rel, _, new in t.EDITS:
        assert fixed[rel].count(new) == 1, new
    assert apply(root) == [] and read(root) == fixed

for i in range(len(t.EDITS)):
    for bad in ({"skip": i}, {"twice": i}):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            write(root, **bad)
            original = read(root)
            try:
                apply(root)
                raise AssertionError(f"거절해야 함: {bad}")
            except SystemExit:
                pass
            assert read(root) == original
print("apply_editor_tabs_check 통과")
