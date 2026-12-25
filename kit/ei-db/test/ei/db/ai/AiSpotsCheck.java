package ei.db.ai;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** 문제가 되기 쉬운 자리 고르기 · 답에 빠진 자리 찾기 점검. main 으로 돌린다. */
public final class AiSpotsCheck {
  private static int count;

  private static void eq(Object actual, Object expected) {
    count++;
    if (!String.valueOf(expected).equals(String.valueOf(actual))) throw new AssertionError(count + "번째\n기대: " + expected + "\n실제: " + actual);
  }

  private static List<AiSpots.Spot> spots(AiLinks.Source s, AiLinks.Source... more) {
    List<AiLinks.Source> all = new ArrayList<>(List.of(more));
    all.add(s);
    return AiSpots.find(List.of(new AiSpots.Look(s, Set.of())), all);
  }

  /** 메서드 몸 하나를 넣은 서비스의 자리들: 「줄 첫낱말」. */
  private static String java(String body, AiLinks.Source... more) {
    StringBuilder b = new StringBuilder();
    for (AiSpots.Spot s : spots(new AiLinks.Source("w/S.java", "class S {\n  static final String DONE = \"20\";\n  public void run(Order in, String qty) {\n" + body + "\n  }\n}\n"), more)) b.append(s.line()).append(' ').append(s.what().split(" ")[0]).append('|');
    return b.toString();
  }

  private static String xml(String body, AiLinks.Source... more) {
    StringBuilder b = new StringBuilder();
    for (AiSpots.Spot s : spots(new AiLinks.Source("w/M.xml", "<mapper namespace=\"a.M\">\n" + body + "\n</mapper>"), more)) b.append(s.line()).append(' ').append(s.method()).append(' ').append(s.what().split(" ")[0]).append('|');
    return b.toString();
  }

  public static void main(String[] args) {
    eq(java("int n = Integer.parseInt(qty);"), "4 숫자로|");
    eq(java("if (qty != null) n = Integer.parseInt(qty);"), "");
    eq(java("int n = Integer.parseInt(\"3\"); // Integer.parseInt(qty)"), "");
    eq(java("a.divide(b);"), "4 나누는|");
    eq(java("x = a / b;\ny = a / 2;\n// a / b"), "4 나누는|");
    eq(java("if (in.getStatus() == DONE) return;\nif (in.getStatus() == \"20\") return;\nif (n == MAX) return;\nif (in == null) return;"), "4 글(String)을|5 글(String)을|");
    eq(java("Object o = list.get(0);"), "4 목록이|");
    eq(java("try { a(); } catch (Exception e) { e.printStackTrace(); }"), "4 예외를|");
    eq(java("try { a(); } catch (Exception e) { throw new X(e); }"), "");
    eq(java("Order o = orderMapper.selectOne(1);\no.getId();"), "5 조회|");
    eq(java("Order o = orderMapper.selectOne(1);\nif (o == null) return;\no.getId();"), "");
    eq(java("List<Order> o = orderMapper.selectList(1);\no.size();"), "");
    eq(java("orderMapper.insertA(1);\norderMapper.deleteB(1);"), "4 @Transactional|");
    eq(java("orderMapper.insertA(1);"), "");
    eq(java("for (Item i : in.getItems()) {\n  i.x(orderMapper.selectOne(1));\n}"), "4 넘겨받은|5 반복문|");
    eq(java("if (in.getItems() != null) for (Item i : in.getItems()) i.x();"), "");
    AiLinks.Source util = new AiLinks.Source("w/Util.java", "class Util {\n  static Num toNum(String s) {\n    if (s == null) return null;\n    return new Num(s);\n  }\n  static Num zero(String s) { return new Num(0); }\n}\n");
    eq(java("Num n = Util.toNum(qty);\nn.add(1);", util), "5 Util.toNum()|");
    eq(java("Num n = Util.zero(qty);\nn.add(1);", util), "");

    eq(xml("<select id=\"a\">SELECT * FROM T ORDER BY ${col}</select>"), "2 a ${col}|");
    eq(xml("<!-- ${col} --><select id=\"a\">SELECT 1 FROM T WHERE A = #{a}</select>"), "");
    eq(xml("<select id=\"a\">SELECT 1 FROM T WHERE 1 = 1\n<if test=\"from != null\">\nAND D BETWEEN #{from} AND #{to}\n</if></select>"), "4 a 이|");
    eq(xml("<select id=\"a\">SELECT 1 FROM T a, U b WHERE a.ID = b.ID(+)\nAND b.CD = #{cd}\nAND b.X(+) = 'Y'</select>"), "3 a 바깥|");
    eq(xml("<update id=\"u\">UPDATE T SET A = 1 WHERE 1 = 1\n<if test=\"id != null\">AND ID = #{id}</if></update>"), "2 u 값이|");
    eq(xml("<update id=\"u\">UPDATE T SET A = 1 WHERE ID = #{id}</update>"), "");
    eq(xml("<delete id=\"d\">DELETE FROM T <where><if test=\"id != null\">AND ID = #{id}</if></where></delete>"), "2 d 값이|");
    eq(xml("<delete id=\"d\">DELETE FROM T <where>ID = #{id}<if test=\"no != null\">AND NO = #{no}</if></where></delete>"), "");
    eq(xml("<delete id=\"d\">DELETE FROM T WHERE <choose><when test=\"id != null\">ID = #{id}</when><otherwise>ID IS NULL</otherwise></choose></delete>"), "");
    AiLinks.Source dto = new AiLinks.Source("w/a/In.java", "package a;\npublic class In {\n  private String id;\n}\n");
    eq(xml("<insert id=\"i\" parameterType=\"a.In\">INSERT INTO T VALUES (#{id}, #{nope})</insert>", dto), "2 i In|");
    eq(xml("<insert id=\"i\" parameterType=\"a.In\">INSERT INTO T VALUES (#{nope})</insert>", new AiLinks.Source("w/a/In.java", "package a;\npublic class In extends Base {\n}\n")), "");

    AiLinks.Source vue = new AiLinks.Source("w/V.vue", "import { api } from '@/api'\nconst c = reactive({ id: '', name: '', nme: '' })\nasync function save() {\n  api.save(c)\n  await api.save(c)\n  api.save(c).then(x)\n}\n");
    AiLinks.Source cond = new AiLinks.Source("w/C.java", "class C { String id; String name; }");
    StringBuilder v = new StringBuilder();
    for (AiSpots.Spot s : spots(vue, cond)) v.append(s.line()).append(' ').append(s.what().split(" ")[0]).append('|');
    eq(v, "2 서버|4 await|");
    eq(spots(vue).size(), 1);

    List<AiSpots.Spot> two = spots(new AiLinks.Source("w/S.java", "class S {\n  public void run(String q) {\n    Integer.parseInt(q);\n  }\n  public void go() {\n    a.divide(b);\n  }\n}\n"));
    eq(two.size(), 2);
    eq(AiSpots.missed(two, "- **L3** `run()` 숫자가 아니면 에러\n- **L5~7** 나누는 값이 0").size(), 0);
    eq(AiSpots.missed(two, "- `run()` 의 parseInt 가 위험").get(0).method(), "go");
    // 줄 번호만 같고 다른 문제를 말한 것은 이 자리를 말한 것이 아니다.
    eq(AiSpots.missed(two, "- **L3** 이름이 길다").size(), 2);
    eq(AiSpots.missed(two, "").size(), 2);
    eq(AiSpots.open("결론\n- 하나\n\n**우선순위:** ① 하나 ② 둘"), "결론\n- 하나");
    eq(AiSpots.open("### 우선순위\n1. 하나\n2. 둘\n"), "");
    eq(AiSpots.open("결론\n- 우선순위를 정한다\n### 2. 다음\n- 둘"), "결론\n- 우선순위를 정한다\n### 2. 다음\n- 둘");
    eq(AiSpots.text(List.of(), null), "");
    eq(AiSpots.text(two, "w/S.java").contains("- L3 run: ") && AiSpots.text(two, null).contains("- S.java:3 run: "), true);
    eq(AiSpots.missed(two, "- `S.java:3` parseInt 에러\n- `S.java:L6` 0 으로 나누기").size(), 0);
    eq(AiSpots.sweep("위험한 코드 있는지 분석해줘") && AiSpots.sweep("이 서비스 리뷰해줘 버그 위주로") && !AiSpots.sweep("저장하면 에러 나는데 왜 그래?") && !AiSpots.sweep("에러 처리는 어디서 해?"), true);
    // 앞 답을 되풀이한 항목과 빈 제목은 빼고 번호를 잇는다.
    String one = "결론\n### 1. 숫자\n- **L3** `run()` parseInt 에러\n\n**우선순위:** ① 하나";
    List<AiSpots.Spot> go = AiSpots.missed(two, one);
    eq(go.size(), 1);
    eq(AiSpots.joined(one, "### 1. 숫자\n- **L3** `run()` 숫자 에러\n\n### 2. 나눗셈\n- **L3** 또 같은 말\n- **L6** `go()` 0 으로 나누기\n\n**우선순위:** ① 하나 ② 둘", go),
       "결론\n### 1. 숫자\n- **L3** `run()` parseInt 에러\n\n### 2. 나눗셈\n- **L6** `go()` 0 으로 나누기\n\n**우선순위:** ① 하나 ② 둘");
    eq(AiSpots.joined(one, "**문제 아님:** L6 앞에서 0 을 거른다", go), "결론\n### 1. 숫자\n- **L3** `run()` parseInt 에러\n\n**문제 아님:** L6 앞에서 0 을 거른다");
    eq(AiSpots.missed(two, one + "\n\n**문제 아님:** L6 앞에서 거른다").size(), 0);
    eq(AiSpots.again(go, one, null).contains("「### 2.」"), true);
    eq(AiSpots.placed("- **L3-4** `run()` parseInt 에러\n글", two, "w/Main.java"), "- **S.java:3-4** `run()` parseInt 에러\n글");
    eq(AiSpots.placed("- **L3** `run()` parseInt 에러\n- **L9** 이름", two, "w/S.java"), "- **L3** `run()` parseInt 에러\n- **L9** 이름");
    eq(AiSpots.left(List.of(), "제목", null) + AiSpots.left(go, "제목", null).contains("- S.java:6 go: "), "true");
    eq(AiSpots.wanted("위험한 코드 있는지 분석해줘") && !AiSpots.wanted("저장 흐름 설명해줘"), true);
    System.out.println("AiSpotsCheck " + count + " ok");
  }
}
