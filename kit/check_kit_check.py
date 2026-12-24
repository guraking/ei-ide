#!/usr/bin/env python3
"""check_kit 점검: 원문만 담은 가짜 소스에 kit 대본을 빌드 순서대로 모두 돌리면 빠진 단계가 없고,
빈 작업 폴더에서는 모든 단계가 빠졌다고 나오며, 한 단계(Defender)를 되돌리면 그 단계만 나오는지 본다."""
import hashlib
import shutil
import subprocess
import sys
import tempfile
from pathlib import Path

import check_kit as c

KIT = c.KIT
PROPS = c.customize.PROPS
APP_INFO = c.customize.APP_INFO


def run(*args):
    subprocess.run([sys.executable, *map(str, args)], check=True, stdout=subprocess.DEVNULL)


def make_source(src):
    """brand · slim · 기본값 · 메뉴 · Git 인증 · Defender 의 원문을 담은 가짜 소스."""
    defaults = c.load("defaults/apply_defaults.py")
    texts = {}
    for rel, old, _ in defaults.EDITS:
        if old != defaults.SVN_BUNDLE_ORIGINAL:  # slim 이 만든다
            texts.setdefault(rel, []).append(old[0] if isinstance(old, tuple) else old)  # 후보 묶음은 첫 원문으로 만든다
    texts.setdefault(APP_INFO, []).append(
        '<names fullname="IntelliJ IDEA" motto="The Leading IDE for Professional Development in Java and Kotlin"/>\n')
    texts.setdefault(PROPS, []).append(
        'fullName { "IntelliJ IDEA Open Source" }\ninstallDirNameHandler { "IntelliJ IDEA OSS" }\n'
        'return "IdeaIC${appInfo.majorVersion}.${appInfo.minorVersionMainPart}"\nx = "ideaIC-$buildNumber"\n')
    for _, old, _ in c.customize.slim_edits():
        texts[PROPS].append(old + "\n")
    defender = c.load("defender/apply_defender.py")
    texts.setdefault(defender.TARGET, []).append(defender.ORIGINAL)
    retry = c.load("git-retry/apply_git_retry.py")
    texts.setdefault(retry.TARGET, []).extend(old for _, old, _ in retry.EDITS)
    status = c.load("git-status/apply_git_status.py")
    for rel, old, _ in status.EDITS:
        texts.setdefault(rel, []).append(old)
    exit_fast = c.load("exit-fast/apply_exit_fast.py")
    texts.setdefault(exit_fast.TARGET, []).extend(old for _, old, _ in exit_fast.EDITS)
    git_widget = c.load("git-widget/apply_git_widget.py")
    texts.setdefault(git_widget.TARGET, []).extend(old for _, old, _ in git_widget.EDITS)
    editor_tabs = c.load("editor-tabs/apply_editor_tabs.py")
    for rel, old, _ in editor_tabs.EDITS:
        texts.setdefault(rel, []).append(old)
    auth = c.load("git-auth/apply_git_auth.py")
    texts.setdefault(auth.TARGET, []).append(auth.ANCHOR)
    menu = c.load("menu/apply_menu.py")
    texts[f"{menu.MODULE}/{menu.PLUGIN_XML}"] = ["<idea-plugin>\n  <extensions>\n  </extensions>\n</idea-plugin>\n"]
    for name, anchor, _added in menu.DEPS:
        texts[f"{menu.MODULE}/{name}"] = [anchor]
    (src / menu.MODULE / menu.JAVA_DIR).mkdir(parents=True)
    (src / c.load("textmate-bundles/apply_textmate_bundles.py").TARGET).mkdir(parents=True)
    for rel, parts in texts.items():
        (src / rel).parent.mkdir(parents=True, exist_ok=True)
        (src / rel).write_bytes("\n//--\n".join(parts).encode("utf-8"))


def apply_all(root):
    src = root / c.SRC_DIR
    run(KIT / "customize.py", src, c.PRODUCT_NAME, "brand")
    run(KIT / "customize.py", src, c.PRODUCT_NAME, "slim")
    for script in ("menu/apply_menu.py", "defaults/apply_defaults.py", "git-auth/apply_git_auth.py",
                   "defender/apply_defender.py", "git-retry/apply_git_retry.py",
                   "git-status/apply_git_status.py", "exit-fast/apply_exit_fast.py",
                   "git-widget/apply_git_widget.py", "editor-tabs/apply_editor_tabs.py",
                   "textmate-bundles/apply_textmate_bundles.py"):
        run(KIT / script, src)
    for folder, target in c.BRAND_DIRS.items():
        shutil.copytree(KIT / "brand" / folder, src / target, dirs_exist_ok=True)
    (root / c.KO_LIB).mkdir(parents=True)
    (root / c.KO_LIB / "localization-ko.jar").write_bytes(b"")
    shutil.copytree(c.compile_plugins.FONT_SOURCE, root / c.compile_plugins.FONT_TARGET.relative_to(c.ROOT))
    drivers = root / c.compile_plugins.DRIVER_TARGET.relative_to(c.ROOT)
    drivers.mkdir(parents=True)
    (drivers / "fake.jar").write_bytes(b"jar")


def main():
    with tempfile.TemporaryDirectory() as tmp:
        root = Path(tmp, "work")
        # 글꼴은 커서(67MB) 작은 가짜 원본 폴더로 바꿔 본다.
        fonts = Path(tmp, "fonts")
        fonts.mkdir()
        (fonts / "Fake.ttf").write_bytes(b"ttf")
        c.compile_plugins.FONT_SOURCE = fonts
        c.compile_plugins.DRIVERS = [("fake/fake.jar", hashlib.sha256(b"jar").hexdigest())]
        assert len(c.missing_steps(root)) == 16, c.missing_steps(root)
        make_source(root / c.SRC_DIR)
        apply_all(root)
        missing = c.missing_steps(root)
        assert missing == [], missing
        defender = c.load("defender/apply_defender.py")
        target = root / c.SRC_DIR / defender.TARGET
        target.write_bytes(target.read_bytes().replace(defender.PATCHED.encode(), defender.ORIGINAL.encode()))
        assert [label for label, _ in c.missing_steps(root)] == ["Defender 제외"], c.missing_steps(root)
        # 소스를 새로 받아 색칠 번들이 없으면 알린다(1107 ~ 1165 는 이 확인이 없어 .vue 색이 빠진 채 나갔다).
        shutil.rmtree(root / c.SRC_DIR / "plugins/textmate/lib/bundles/vue")
        assert "TextMate 색칠 번들" in [label for label, _ in c.missing_steps(root)]
        # 판을 올린 뒤 옛 드라이버가 남아 있으면 다시 맞추라고 한다.
        (root / "bundled-plugins/ei-db/drivers/old.jar").write_bytes(b"old")
        assert "DB 드라이버" in [label for label, _ in c.missing_steps(root)]
    print("check_kit 점검 통과")


if __name__ == "__main__":
    main()
