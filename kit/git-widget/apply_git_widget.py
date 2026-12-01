#!/usr/bin/env python3
"""상단 툴바의 브랜치 단추(예: 「main」)를 누르면 Moa 「브랜치 바꾸기」 창을 연다.

사용법: python kit\\git-widget\\apply_git_widget.py <intellij-community 폴더>

IntelliJ 는 이 단추에서 업데이트 · 커밋 · 새 브랜치 · 저장소 · 공통 브랜치가 섞인 목록을 띄우고,
브랜치를 바꾸려면 브랜치 옆 「>」 를 눌러 다시 「체크아웃」 을 골라야 한다.
kinggura-sync 의 KingGura.SwitchBranch 동작이 있으면 그 창(찾기 칸 + 브랜치 목록 하나)을 열고,
없으면(플러그인을 끈 경우) IntelliJ 목록 그대로다. 저장소가 없을 때 뜨는 「저장소 만들기」 목록은 그대로다.
IntelliJ 목록은 그 창의 「전체 메뉴…」 단추와 Git 메뉴 · 단축키(Git.Branches)로 계속 열 수 있다.

고칠 원문을 정확히 한 번 찾지 못하면 아무 파일도 바꾸지 않는다. 고치기 전 원본은
<intellij-community>/../backup/<시각>-before-gitwidget/ 에 남긴다. 두 번 실행해도 같은 결과가 된다.
"""
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))
import patchlib  # noqa: E402

TARGET = "plugins/git4idea/frontend/src/com/intellij/vcs/git/frontend/widget/GitToolbarWidgetAction.kt"

ICON_LINE = "private val WIDGET_ICON = AllIcons.General.Vcs\n"
CONSTANT = ICON_LINE + (
    "// Moa: 이 단추가 여는 「브랜치 바꾸기」 동작(kinggura-sync plugin.xml 의 id).\n"
    "private const val MOA_SWITCH_BRANCH_ACTION = \"KingGura.SwitchBranch\"\n")

POPUP = (
    "      is GitWidgetState.OnRepository, GitWidgetState.GitRepositoriesNotLoaded, -> {\n"
    "        val holder = GitRepositoriesHolder.getInstance(project)\n")
POPUP_NEW = (
    "      is GitWidgetState.OnRepository, GitWidgetState.GitRepositoriesNotLoaded, -> {\n"
    "        // Moa: 「브랜치 바꾸기」 창을 연다. 그 동작이 없으면 IntelliJ 브랜치 목록.\n"
    "        val moaSwitch = ActionManager.getInstance().getAction(MOA_SWITCH_BRANCH_ACTION)\n"
    "        if (moaSwitch != null) {\n"
    "          ActionUtil.performAction(moaSwitch, event)\n"
    "          return null\n"
    "        }\n"
    "        val holder = GitRepositoriesHolder.getInstance(project)\n")

EDITS = [(TARGET, ICON_LINE, CONSTANT), (TARGET, POPUP, POPUP_NEW)]


def patch(text):
    """두 곳을 고친 글. 이미 모두 고쳐져 있으면 None. 원문이 정확히 한 번 있지 않으면 ValueError."""
    changed = False
    for _, old, new in EDITS:
        fixed = patchlib.edit(text, old, new)
        if fixed is not None:
            text, changed = fixed, True
    return text if changed else None


def main():
    if len(sys.argv) != 2:
        raise SystemExit(__doc__)
    patchlib.apply_edits(Path(sys.argv[1]).resolve(), EDITS, tag="gitwidget")


if __name__ == "__main__":
    main()
