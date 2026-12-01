#!/usr/bin/env python3
"""apply_git_widget.patch 자체 점검: 한 번 고침, 두 번째는 그대로, 원문이 없거나 둘이면 거절."""
import apply_git_widget as t

SAMPLE = "a\n" + t.ICON_LINE + "b\n" + t.POPUP + "c\n"
EXPECTED = "a\n" + t.CONSTANT + "b\n" + t.POPUP_NEW + "c\n"

fixed = t.patch(SAMPLE)
assert fixed == EXPECTED, fixed
assert t.patch(fixed) is None
# 동작이 없으면 IntelliJ 목록으로 이어진다(holder 줄이 그대로 뒤에 남는다).
assert t.POPUP_NEW.endswith(t.POPUP.splitlines(keepends=True)[1])
for bad in ("a\n", SAMPLE + t.POPUP):
    try:
        t.patch(bad)
        raise AssertionError("거절해야 함")
    except ValueError:
        pass
print("apply_git_widget_check 통과")
