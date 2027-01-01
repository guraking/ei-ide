package ei.db.bench;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** 쿼리 예제 찾기. 띄어 쓴 단어가 모두 든 예제를 주며, 그룹 · 제목에 다 든 것이 먼저 온다. 같은 뜻으로 쓰는 단어는 서로 통한다. */
public final class ExampleSearch {
  private static final List<List<String>> SAME = List.of(
      List.of("최신", "최근", "마지막"),
      List.of("제거", "지우기", "삭제", "delete"),
      List.of("1건", "한 건", "한 줄", "하나"),
      List.of("상위", "앞에서", "top"),
      List.of("일괄", "여러 건", "여러 줄", "한꺼번에", "bulk"),
      List.of("수정", "update", "변경"),
      List.of("등록", "insert", "넣기"),
      List.of("조인", "join"),
      List.of("건수", "개수", "count"),
      List.of("합계", "sum"),
      List.of("페이징", "페이지", "paging"),
      List.of("트리", "계층", "나무"),
      List.of("분석", "over", "윈도우"));

  private record Entry(Examples.Example example, String head, String all) {}

  private final List<Entry> entries = new ArrayList<>(Examples.ALL.size());

  public ExampleSearch() {
    for (Examples.Example e : Examples.ALL) {
      String head = (e.group() + " " + e.title()).toLowerCase(Locale.ROOT);
      entries.add(new Entry(e, head, head + " " + (e.description() + " " + e.oracle() + " " + e.postgres()).toLowerCase(Locale.ROOT)));
    }
  }

  /** 찾는 글이 비었으면 전부, 원래 순서로. */
  public List<Examples.Example> find(String text) {
    String[] words = text.strip().toLowerCase(Locale.ROOT).split("\\s+");
    List<Examples.Example> first = new ArrayList<>();
    List<Examples.Example> rest = new ArrayList<>();
    for (Entry e : entries) {
      if (hasAll(e.head(), words)) first.add(e.example());
      else if (hasAll(e.all(), words)) rest.add(e.example());
    }
    first.addAll(rest);
    return first;
  }

  private static boolean hasAll(String text, String[] words) {
    for (String w : words) if (!has(text, w)) return false;
    return true;
  }

  private static boolean has(String text, String word) {
    if (text.contains(word)) return true;
    for (List<String> same : SAME) {
      if (!same.contains(word)) continue;
      for (String s : same) if (text.contains(s)) return true;
    }
    return false;
  }
}
