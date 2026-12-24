package ei.db.front;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 고칠 내용을 할 일마다 나누기 자체 점검: java -cp out:test-out ei.db.front.FixTasksCheck */
public class FixTasksCheck {
  static List<String> texts(String request) {
    List<String> out = new ArrayList<>();
    for (FixTasks.Task t : FixTasks.split(request)) out.add((t.follows() ? "+" : "") + t.text());
    return out;
  }

  static void eq(Object a, Object b) { FixRankCheck.eq(a, b); }

  static void split() {
    eq(texts(""), List.of());
    eq(texts("담당자 이름하고 이메일도 저장되게"), List.of("담당자 이름하고 이메일도 저장되게"));
    for (String t : List.of("이메일을 저장 하고", "이메일 필드를 필수로 하고", "담당자 이메일을 업데이트하고", "전화번호 형식을 통일하고")) eq(texts(t + " 목록에 표시"), List.of(t, "+목록에 표시"));
    eq(texts("이메일을 저장하고 목록에 표시"), List.of("이메일을 저장하고", "+목록에 표시"));
    eq(texts("담당자 이메일도 저장되게"), List.of("담당자 이메일도 저장되게"));
    eq(texts("저장할 때 담당자 이메일도 넣고, 목록에도 보이고, 검색 조건에도 추가"), List.of("저장할 때 담당자 이메일도 넣고", "+목록에도 보이고", "+검색 조건에도 추가"));
    eq(texts("이메일을 저장하고 목록에 보이게 해줘. 삭제 버튼은 없애줘"), List.of("이메일을 저장하고", "+목록에 보이게 해줘.", "+삭제 버튼은 없애줘"));
    // 명사 · 「하고 싶어」 는 자르지 않는다
    eq(texts("재고 수량, 입고, 출고 창고 코드를 목록에 추가하고 싶어"), List.of("재고 수량, 입고, 출고 창고 코드를 목록에 추가하고 싶어"));
    // 한 낱말 토막은 옆에 붙는다
    eq(texts("저장하고 목록을 다시 조회"), List.of("저장하고 목록을 다시 조회"));
    eq(texts("주문 화면 수정:\n1. 담당자 이메일 저장\n   메일 형식 검사도\n2) 목록에도 보이게\n\n- 저장 버튼 두 번 눌림 막기"),
        List.of("담당자 이메일 저장 메일 형식 검사도", "+목록에도 보이게", "저장 버튼 두 번 눌림 막기"));
    eq(texts("이메일 저장\r\n전화번호 조회"), List.of("이메일 저장", "전화번호 조회"));
    StringBuilder many = new StringBuilder();
    for (int i = 1; i <= 30; i++) many.append(i).append(". 할 일 ").append(i).append('\n');
    List<FixTasks.Task> cut = FixTasks.split(many.toString());
    eq(cut.size(), FixTasks.MAX_TASKS);
    eq(cut.get(cut.size() - 1).text().endsWith("할 일 30"), true);
  }

  static void fields() {
    Map<String, Set<String>> l = Map.of("담당자 이메일", Set.of("managerEmail"), "주문 번호", Set.of("orderNo"));
    List<FixRank.Task> t = FixRank.tasks("저장할 때 담당자 이메일도 넣고, 목록에도 보이게", l, Set.of());
    eq(t.get(0).fields(), List.of("managerEmail"));
    eq(t.get(1).fields(), List.of("managerEmail"));
    // 따로 적은 할 일은 앞의 필드를 잇지 않는다
    t = FixRank.tasks("- 담당자 이메일 저장\n- 저장 버튼 두 번 눌림 막기\n- 목록에도 보이게", l, Set.of());
    eq(t.get(1).fields(), List.of());
    eq(t.get(2).fields(), List.of("managerEmail"));
    // 세는 법을 고치는 말에 나온 필드는 세는 기준이다. 넣거나 보이라는 할 일의 것만 새 필드다
    eq(FixRank.tasks("담당자 이메일이 같으면 한 건으로 집계되어야 함.", l, Set.of()).get(0).fields(), List.of());
    t = FixRank.tasks("- 담당자 이메일이 같은 품목도 같이 Count되어야 함\n- 목록에 담당자 이메일도 보이게", l, Set.of());
    eq(t.get(0).fields(), List.of());
    eq(t.get(1).fields(), List.of("managerEmail"));
    t = FixRank.tasks("- 담당자 이메일로 검색되게\n- 목록 건수가 안 맞음", l, Set.of());
    eq(t.get(0).fields(), List.of("managerEmail"));
    for (String said : List.of("담당자 이메일이 누락됨", "상세 화면에 담당자 이메일이 안 나옴", "담당자 이메일을 입력받게", "담당자 이메일 수정되게")) {
      eq(FixRank.tasks("- " + said + "\n- 건수도 틀림", l, Set.of()).get(0).fields(), List.of("managerEmail"));
    }
    eq(FixRank.tasks("담당자 이메일이 같은 건 집계 누락", l, Set.of()).get(0).fields(), List.of());
    eq(FixRank.tasks("담당자 이메일별 건수도 화면에 보이게", l, Set.of()).get(0).fields(), List.of("managerEmail"));
    eq(FixRank.tasks("", l, Set.of()), List.of(new FixRank.Task("", List.of())));
  }

  static void merged() {
    FixRank.Row a = new FixRank.Row(0, 9, List.of(), List.of(), List.of("x"));
    FixRank.Row b = new FixRank.Row(1, 5, List.of("x"), List.of(), List.of());
    FixRank.Row c = new FixRank.Row(2, 0, List.of(), List.of(), List.of());
    List<FixRank.Row> m = FixRank.merge(List.of(List.of(a, b, c), List.of(new FixRank.Row(2, 7, List.of("y"), List.of(), List.of()), new FixRank.Row(0, 1, List.of(), List.of(), List.of()), new FixRank.Row(1, 0, List.of("y"), List.of(), List.of()))));
    eq(m.stream().map(FixRank.Row::spot).toList(), List.of(2, 1, 0));
    eq(m.get(1).missing(), List.of("x", "y"));
    eq(m.get(2).present(), List.of("x"));
    eq(FixRank.merge(List.of(List.of(a, b))), List.of(a, b));
  }

  public static void main(String[] args) {
    split();
    fields();
    merged();
    System.out.println("FixTasksCheck OK");
  }
}
