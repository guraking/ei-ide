package kinggura.sync;

import java.util.List;

/** 자체 점검: 다른 이름 서버 브랜치를 따라가는지 가르기, 바로잡을 같은 이름 서버 브랜치 고르기. */
public class WrongUpstreamCheck {
  public static void main(String[] args) {
    // 이름이 다르면 잘못, 대소문자만 다르면 같은 브랜치.
    eq(WrongUpstream.wrong("feature/gpm/me", "develop"), true);
    eq(WrongUpstream.wrong("develop", "develop"), false);
    eq(WrongUpstream.wrong("Feature/gpm/me", "feature/gpm/me"), false);
    eq(WrongUpstream.wrong("master", "main"), true);

    // 같은 철자가 먼저, 없으면 대소문자만 다른 것(목록 앞쪽), 둘 다 없으면 null.
    eq(WrongUpstream.sameName("feature/me", List.of("develop", "Feature/me", "feature/me")), "feature/me");
    eq(WrongUpstream.sameName("feature/me", List.of("develop", "FEATURE/me", "Feature/me")), "FEATURE/me");
    eq(WrongUpstream.sameName("feature/me", List.of("develop", "main")), null);
    eq(WrongUpstream.sameName("feature/me", List.of()), null);
    // 앞부분만 같은 이름은 같은 브랜치가 아니다.
    eq(WrongUpstream.sameName("feature/me", List.of("feature/me2", "feature")), null);
    System.out.println("WrongUpstreamCheck 통과");
  }

  private static void eq(Object actual, Object expected) {
    if (actual == null ? expected != null : !actual.equals(expected)) {
      throw new AssertionError("기대 " + expected + ", 실제 " + actual);
    }
  }
}
