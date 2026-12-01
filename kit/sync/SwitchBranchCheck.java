package kinggura.sync;

import java.util.List;

/** 자체 점검: 브랜치 바꾸기 목록 순서 · 거르기 · 새 브랜치 줄, Stash 이름표 찾기. */
public class SwitchBranchCheck {
  public static void main(String[] args) {
    SwitchBranch.Branches back = new SwitchBranch.Branches("main", List.of("main", "feature/b", "Feature/a"),
                                                           List.of("HEAD", "main", "develop", "feature/b"));
    SwitchBranch.Branches front = new SwitchBranch.Branches("develop", List.of("develop"), List.of("develop", "main", "release"));
    // 지금 브랜치 → 내 브랜치 → 서버에만, 각각 대소문자 무시 이름순. 서버 HEAD 는 빠진다.
    eq(names(SwitchBranch.entries(List.of(back), "")), List.of("main", "Feature/a", "feature/b", "develop"));
    eq(SwitchBranch.entries(List.of(back), "").get(0).current(), true);
    eq(SwitchBranch.entries(List.of(back), "").get(3).remoteOnly(), true);
    // 두 저장소: 한쪽에서 지금 브랜치면 위로, 한쪽이라도 내 브랜치면 「서버에만」 이 아니다.
    eq(names(SwitchBranch.entries(List.of(back, front), "")), List.of("develop", "main", "Feature/a", "feature/b", "release"));
    eq(SwitchBranch.entries(List.of(back, front), "").get(4).remoteOnly(), true);
    // 찾기: 대소문자 무시, 앞뒤 빈칸 무시.
    // 맞는 이름이 없는 글이면 맨 위에 「새 브랜치 만들기」 줄이 붙는다(아래 새 브랜치 점검).
    eq(names(SwitchBranch.entries(List.of(back), " FEAT ")), List.of("FEAT", "Feature/a", "feature/b"));
    eq(names(SwitchBranch.entries(List.of(back), "없음")), List.of("없음"));
    // 저장소를 하나도 안 고르면 빈 목록.
    eq(SwitchBranch.entries(List.of(), "").isEmpty(), true);
    // 브랜치 없는 저장소(detached HEAD).
    eq(names(SwitchBranch.entries(List.of(new SwitchBranch.Branches(null, List.of("a"), List.of())), "")), List.of("a"));

    // 새 브랜치 줄: 같은 이름(대소문자 무시)이 내 브랜치 · 서버 · 지금 브랜치 어디에도 없을 때만, 맨 위에 친 글(앞뒤 빈칸 뺌) 그대로.
    List<SwitchBranch.Entry> typed = SwitchBranch.entries(List.of(back), " feat ");
    eq(typed.get(0), new SwitchBranch.Entry("feat", false, false, true));
    eq(names(typed), List.of("feat", "Feature/a", "feature/b"));
    eq(SwitchBranch.entries(List.of(back), "FEATURE/B").get(0).create(), false);
    eq(SwitchBranch.entries(List.of(back), "Develop").get(0).create(), false);
    eq(SwitchBranch.entries(List.of(back), "MAIN").get(0).create(), false);
    eq(names(SwitchBranch.entries(List.of(back), "새기능")), List.of("새기능"));
    // 빈 찾기 칸 · 저장소를 안 고름이면 새 브랜치 줄이 없다.
    eq(SwitchBranch.entries(List.of(back), "  ").get(0).create(), false);
    eq(SwitchBranch.entries(List.of(), "new").isEmpty(), true);
    // 폴더 부분은 있는 브랜치의 대소문자에 맞춘다: 서버에 많은 쪽 → 없으면 내 브랜치 → 없으면 친 그대로. 마지막 이름은 친 그대로.
    SwitchBranch.Branches mixed = new SwitchBranch.Branches("main", List.of("main", "Feature/mine"),
                                                            List.of("feature/a", "feature/b", "Feature/c", "fix/Gpm/x"));
    eq(SwitchBranch.fitFolders(List.of(mixed), "FEATURE/New"), "feature/New");
    eq(SwitchBranch.fitFolders(List.of(mixed), "FIX/gpm/y"), "fix/Gpm/y");
    eq(SwitchBranch.fitFolders(List.of(mixed), "fix/other/y"), "fix/other/y");
    eq(SwitchBranch.fitFolders(List.of(new SwitchBranch.Branches("main", List.of("Feature/mine"), List.of())), "feature/z"), "Feature/z");
    eq(SwitchBranch.fitFolders(List.of(mixed), "hotfix/z"), "hotfix/z");
    eq(SwitchBranch.fitFolders(List.of(mixed), "Plain"), "Plain");
    eq(SwitchBranch.fitFolders(List.of(), "A/b"), "A/b");
    // 「feat」 은 「feature」 폴더가 아니다(「/」 까지 견줌).
    eq(SwitchBranch.fitFolders(List.of(mixed), "FEAT/q"), "FEAT/q");
    eq(SwitchBranch.entries(List.of(mixed), "Feature/New").get(0), new SwitchBranch.Entry("feature/New", false, false, true));
    // 같은 수면 문자열 순 앞(대문자가 앞).
    eq(SwitchBranch.fitFolders(List.of(new SwitchBranch.Branches(null, List.of(), List.of("Bug/a", "bug/b"))), "BUG/c"), "Bug/c");

    // 올리기 실패 안내: 권한 없음 · 모르는 영어 원문은 한국어 안내로, 한국어 원문은 그대로.
    eq(SwitchBranch.pushReason("remote: You are not allowed to upload code.\nfatal: unable to access").contains("write_repository"), true);
    eq(SwitchBranch.pushReason("remote: GitLab: pre-receive hook declined").contains("Show Log"), true);
    eq(SwitchBranch.pushReason("fatal: unable to access 'https://x/': Could not resolve host: x").contains("Could not"), false);
    eq(SwitchBranch.pushReason("서버 응답이 없어 멈췄습니다"), "서버 응답이 없어 멈췄습니다");

    // 만들 때 다시 보는 저장소별 확인도 같은 규칙.
    eq(SwitchBranch.has(back, "DEVELOP"), true);
    eq(SwitchBranch.has(back, "feature/A"), true);
    eq(SwitchBranch.has(back, "feat"), false);

    eq(SwitchBranch.stashLabel("feature/x"), "Moa switch-branch [feature/x]");
    String list = "stash@{0}\tOn feature/xy: Moa switch-branch [feature/xy]\n"
                  + "stash@{1}\tOn main: WIP\n"
                  + "stash@{2}\tOn feature/x: Moa switch-branch [feature/x]\n"
                  + "stash@{3}\tOn feature/x: Moa switch-branch [feature/x]\n";
    // 가장 최근 것, 이름이 앞부분만 같은 브랜치(feature/xy)는 아니다.
    eq(SwitchBranch.ourStash(list, "feature/x"), "stash@{2}");
    eq(SwitchBranch.ourStash(list, "feature/xy"), "stash@{0}");
    eq(SwitchBranch.ourStash(list, "main"), null);
    eq(SwitchBranch.ourStash("", "main"), null);
    eq(SwitchBranch.ourStash("stash@{0}\tOn main: Moa switch-branch [main]\r\n", "main"), "stash@{0}");
    // 충돌로 옮겨 둔 Stash 는 다시 꺼내자고 묻지 않는다.
    eq(SwitchBranch.ourStash("stash@{0}\t" + SwitchBranch.conflictLabel("main") + "\nstash@{1}\tOn main: Moa switch-branch [main]\n", "main"), "stash@{1}");
    eq(SwitchBranch.ourStash("stash@{0}\t" + SwitchBranch.conflictLabel("main") + "\n", "main"), null);
    // 철자가 같은 것 먼저, 없으면 대소문자만 다른 것(윈도우 git 은 같은 브랜치로 본다).
    eq(SwitchBranch.match(List.of("Feature/x", "feature/x"), "feature/x"), "feature/x");
    eq(SwitchBranch.match(List.of("Feature/x", "main"), "feature/x"), "Feature/x");
    eq(SwitchBranch.match(List.of("feature/xy"), "feature/x"), null);
    eq(SwitchBranch.match(List.of(), "main"), null);
    System.out.println("SwitchBranchCheck 통과");
  }

  private static List<String> names(List<SwitchBranch.Entry> entries) {
    return entries.stream().map(SwitchBranch.Entry::name).toList();
  }

  private static void eq(Object actual, Object expected) {
    if (expected == null ? actual != null : !expected.equals(actual)) throw new AssertionError("기대 " + expected + ", 실제 " + actual);
  }
}
