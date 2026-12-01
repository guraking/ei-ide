package kinggura.sync;

import java.util.List;

/** 자체 점검: 브랜치 바꾸기 목록 순서 · 거르기, Stash 이름표 찾기. */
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
    eq(names(SwitchBranch.entries(List.of(back), " FEAT ")), List.of("Feature/a", "feature/b"));
    eq(SwitchBranch.entries(List.of(back), "없음").isEmpty(), true);
    // 저장소를 하나도 안 고르면 빈 목록.
    eq(SwitchBranch.entries(List.of(), "").isEmpty(), true);
    // 브랜치 없는 저장소(detached HEAD).
    eq(names(SwitchBranch.entries(List.of(new SwitchBranch.Branches(null, List.of("a"), List.of())), "")), List.of("a"));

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
