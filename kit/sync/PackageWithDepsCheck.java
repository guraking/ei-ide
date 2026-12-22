package kinggura.sync;

import java.util.List;
import java.util.Map;

/** 자체 점검: 의존 저장소까지 패키지의 install 순서(쓰이는 것이 먼저, 한 번씩, 고른 프로젝트는 빠짐). */
public class PackageWithDepsCheck {
  public static void main(String[] args) {
    // gpm → common, serviceadapter. serviceadapter → common.
    Map<String, List<String>> office = Map.of("gpm", List.of("common", "serviceadapter"),
                                              "serviceadapter", List.of("common"));
    eq(PackageWithDeps.buildOrder("gpm", n -> office.getOrDefault(n, List.of())), List.of("common", "serviceadapter"));
    // 디펜던시 순서가 바뀌어도 쓰이는 것이 먼저.
    Map<String, List<String>> reversed = Map.of("gpm", List.of("serviceadapter", "common"),
                                                "serviceadapter", List.of("common"));
    eq(PackageWithDeps.buildOrder("gpm", n -> reversed.getOrDefault(n, List.of())), List.of("common", "serviceadapter"));
    // 소스로 붙은 의존이 없으면 빈 목록(package 만 돈다).
    eq(PackageWithDeps.buildOrder("gpm", n -> List.of()), List.of());
    // 두 갈래가 같은 것을 쓰면 한 번만.
    Map<String, List<String>> diamond = Map.of("app", List.of("a", "b"), "a", List.of("core"), "b", List.of("core"));
    eq(PackageWithDeps.buildOrder("app", n -> diamond.getOrDefault(n, List.of())), List.of("core", "a", "b"));
    // 서로 쓰는 고리 · 자기 자신을 다시 쓰는 고리에서도 멈추고 고른 프로젝트는 넣지 않는다.
    Map<String, List<String>> cycle = Map.of("app", List.of("a"), "a", List.of("b"), "b", List.of("a", "app"));
    eq(PackageWithDeps.buildOrder("app", n -> cycle.getOrDefault(n, List.of())), List.of("b", "a"));
    System.out.println("PackageWithDepsCheck 통과");
  }

  private static void eq(Object actual, Object expected) {
    if (!expected.equals(actual)) throw new AssertionError("기대 " + expected + ", 실제 " + actual);
  }
}
