package ei.db.front;

import java.util.List;
import java.util.Set;

/** FixFile 점검. */
public final class FixFileCheck {
  public static void main(String[] args) {
    tails();
    FixFile xml = file("OrderMapper.xml", "<mapper/>", FixSpot.Kind.UPDATE, "<mapper/>");
    FixFile dto = file("Order.java", "class Order {}", FixSpot.Kind.DTO, "class Order {}");
    FixFile vue = file("OrderView.vue", "<template/>", FixSpot.Kind.SCREEN, "<template/>");
    List<FixFile> sorted = FixFile.sorted(List.of(vue, xml, dto));
    eq(sorted, List.of(dto, xml, vue));

    String first = FixFile.prompt("이메일 추가", "저장", "", sorted, List.of(), dto).user();
    String second = FixFile.prompt("이메일 추가", "저장", "", sorted, List.of(new NewFile("Order.java", "바꾼 줄")), xml).user();
    eq(first.contains("없는 필드: managerEmail / 필드 추가"), true);
    eq(second.startsWith(first.substring(0, first.indexOf("[이번 파일]"))), true);
    eq(second.contains("── Order.java ──\n바꾼 줄"), true);

    eq(xml.stillMissing("MANAGER_EMAIL = #{x}"), List.of());
    eq(xml.stillMissing("BUYER"), List.of("managerEmail"));

    // 짧으면 전부, 길면 앞부분과 체크한 곳만. 떨어진 조각을 이은 쿼리도 찾는다.
    String head = "<mapper>\n" + "  <!-- 앞 -->\n".repeat(FixFile.HEAD / 14 + 20);
    String gap = "  <!-- 사이 -->\n".repeat(1_000);
    String save = "  <update id=\"save\">\n    UPDATE A\n  </update>";
    String cond = "<sql id=\"cond\">\n    AND B = 1\n  </sql>";
    String text = head + gap + "  " + cond + "\n" + gap + save + "\n" + gap + "</mapper>";
    FixFile big = file("Big.xml", text, FixSpot.Kind.UPDATE, save.strip() + "\n" + cond + "\n");
    String shown = big.shown();
    eq(shown.contains(save) && shown.contains(cond) && shown.startsWith("<mapper>"), true);
    eq(shown.length() < FixFile.HEAD + 1_000, true);
    eq(xml.shown(), "<mapper/>");
    eq(file("Big.xml", text, FixSpot.Kind.UPDATE, "없는 글").shown(), text);

    eq(big.apply("<<<<<<< SEARCH\n    UPDATE A\n=======\n    UPDATE B\n>>>>>>> REPLACE").text(), text.replace("UPDATE A", "UPDATE B"));
    // 쿼리는 그 문장 안에서만 본다. SET · GET 은 필드로 친다.
    FixSpot select = new FixSpot(FixSpot.Kind.SELECT, "M.xml · list", "", FixSpot.Side.NONE, Set.of(), "", 0);
    FixFile query = new FixFile("M.xml", "", List.of(new FixFile.Point(select, "", List.of("managerEmail"), List.of())));
    String other = "<insert id=\"add\">#{managerEmail}</insert>";
    eq(query.stillMissing("<select id=\"list\">SELECT A.MGR_EMAIL</select>" + other), List.of("managerEmail"));
    eq(query.stillMissing("<select id=\"list\">SELECT A.MGR_EMAIL AS MANAGER_EMAIL</select>" + other), List.of());
    // 안에 다른 DTO 가 든 resultMap 이면 그 안에 있어야 한다. 별칭만 붙인 것은 빠진 것이다. 다른 파일의 resultMap 은 알 수 없다
    String mapped = "<select id=\"list\" resultMap=\"m\">SELECT A.MGR_EMAIL AS MANAGER_EMAIL</select>";
    eq(query.stillMissing("<resultMap id=\"m\" type=\"O\"><result property=\"no\"/><collection property=\"items\"/></resultMap>" + mapped), List.of("managerEmail"));
    eq(query.stillMissing("<resultMap id=\"m\" type=\"O\"><result property=\"no\"/></resultMap>" + mapped), List.of());
    eq(query.stillMissing("<resultMap id=\"m\"><collection property=\"items\" select=\"items\"/></resultMap>" + mapped), List.of());
    eq(query.stillMissing("<mapper namespace=\"a.M\"><resultMap id=\"m\" extends=\"b.M.m\"><collection property=\"items\"/></resultMap>" + mapped), List.of());
    eq(query.stillMissing("<resultMap id=\"b\"><result property=\"managerEmail\"/></resultMap><resultMap id=\"m\" type=\"O\" extends=\"b\"/>" + mapped), List.of());
    eq(query.stillMissing("<sql id=\"c\"><if test=\"managerEmail != null\">AND A.MGR_EMAIL = #{managerEmail}</if></sql><select id=\"list\">SELECT A.MGR_EMAIL <include refid=\"c\"/></select>"), List.of("managerEmail"));
    eq(FixFile.prompt("이메일", "저장", "", List.of(query), List.of(), query).user().contains("없는 필드: managerEmail (조회 결과에 이 이름이 없다. 칼럼이 이미 있어도 이름이 다르면 AS MANAGER_EMAIL 로"), true);
    eq(query.stillMissing(mapped + other), List.of());
    // 검색 조건은 #{} 로 받으면 된다. 돌려주는 이름은 보지 않는다
    FixFile where = new FixFile("M.xml", "", List.of(new FixFile.Point(select, "", List.of(), List.of("managerEmail"))));
    eq(where.stillMissing("<select id=\"list\">SELECT A.NO WHERE A.MGR_EMAIL = #{managerEmail}</select>"), List.of());
    eq(where.stillMissing("<select id=\"list\">SELECT A.MANAGER_EMAIL</select>" + other), List.of("managerEmail"));
    eq(asked(where).contains("없는 검색 조건: managerEmail") && !asked(where).contains("별칭을 붙인다)"), true);
    // 빠진 필드가 없는 요청(로직만 바꾸는 말)이면 끝에 요청을 다시 적는다. 다른 파일에 빠진 필드가 있으면 이 파일은 그대로일 수 있다
    FixSpot save1 = new FixSpot(FixSpot.Kind.SERVICE, "S.save", "", FixSpot.Side.NONE, Set.of(), "", 0);
    FixFile logic = new FixFile("S.java", "class S {}", List.of(new FixFile.Point(save1, "", List.of(), List.of())));
    FixFile told = new FixFile("S.java", "class S {}", List.of(new FixFile.Point(save1, "발행을 넣는다", List.of(), List.of())));
    eq(asked(logic).contains("[꼭 고칠 것] 사용자가") && asked(logic).endsWith("1. 이메일\n"), true);
    eq(FixFile.prompt("저장할 때 이벤트를 발행해줘. 키는 IdMaker 로 만들어", "", "", List.of(logic), List.of(), logic).user().endsWith("1. 저장할 때 이벤트를 발행해줘.\n2. 키는 IdMaker 로 만들어\n"), true);
    eq(FixFile.prompt("이메일", "", "", List.of(dto, logic), List.of(), logic).user().contains("[꼭 고칠 것]"), false);
    eq(FixFile.prompt("이메일", "", "", List.of(dto, told), List.of(), told).user().contains("[꼭 고칠 것] 사용자가"), true);
    // 요청에 적은 유틸을 import 만 하고 안 쓴 것을 알린다. 주입받는 클래스는 이름 없이 쓰여 보지 않는다
    String list = "[실제 메서드] 설명\nclass a.b.IdMaker\n  new IdMaker()\n  static String nextKey()\nclass a.b.OrderMapper\n  int save(Order o)\n";
    eq(FixFile.unused("키는 IdMaker 로, OrderMapper 로 저장", list, List.of("import a.b.IdMaker;\nclass S {}")), List.of("IdMaker"));
    eq(FixFile.unused("키는 IdMaker 로", list, List.of("import a.b.IdMaker;\nIdMaker.nextKey();")), List.of());
    eq(FixFile.unused("이메일 추가", list, List.of("")), List.of());
    eq(FixFile.listed(list), Set.of("IdMaker", "OrderMapper"));
    // 유틸은 서비스가 부른다. 뒤에 컨트롤러가 있어도 서비스에 묻는다
    FixFile web = new FixFile("C.java", "", List.of(new FixFile.Point(new FixSpot(FixSpot.Kind.CONTROLLER, "C.save", "", FixSpot.Side.NONE, Set.of(), "", 0), "", List.of(), List.of())));
    eq(logic.callsUtils(List.of(dto, logic, web, vue)) && !web.callsUtils(List.of(dto, logic, web, vue)) && web.callsUtils(List.of(dto, web, vue)), true);
    eq(FixFile.again(List.of("IdMaker"), List.of(), List.of()).contains("소스에 없다"), false);
    // 한 번 더 물은 답은 원래 글이나 앞 답을 넣은 글 어느 쪽을 기준으로 적어도 들어간다
    FixFile q = file("Q.xml", "<a>\n  SELECT A.X\n  FROM T A\n</a>\n", FixSpot.Kind.SELECT, "SELECT A.X");
    AiEdits.Result wrong = q.apply("<<<<<<< SEARCH\n  SELECT A.X\n=======\n  SELECT R.NOPE\n>>>>>>> REPLACE");
    String good = "<a>\n  SELECT B.OK\n  FROM T A\n</a>\n";
    eq(q.apply(wrong, "<<<<<<< SEARCH\n  SELECT R.NOPE\n=======\n  SELECT B.OK\n>>>>>>> REPLACE").text(), good);
    eq(q.apply(wrong, "<<<<<<< SEARCH\n  SELECT A.X\n=======\n  SELECT B.OK\n>>>>>>> REPLACE").text(), good);
    eq(q.apply(wrong, "<<<<<<< SEARCH\n  SELECT Z.Z\n=======\n  SELECT B.OK\n>>>>>>> REPLACE").applied(), 0);
    // resultMap 을 쓰면 resultMap 에, 별칭이 자바 이름이면 그 모양으로
    eq(asked(file("M.xml", "<resultMap id=\"m\"><result property=\"no\"/></resultMap>" + mapped, FixSpot.Kind.SELECT, mapped)).contains("resultMap 에도 property=\"managerEmail\""), true);
    eq(asked(file("M.xml", "", FixSpot.Kind.SELECT, "SELECT A.NO AS orderNo")).contains("AS managerEmail 로 별칭"), true);
    eq(asked(file("M.xml", "", FixSpot.Kind.SELECT, "SELECT A.NO AS \"orderNo\"")).contains("AS \"managerEmail\" 로 별칭"), true);
    // foreach · bind 로 받아도 조건이다
    eq(where.stillMissing("<select id=\"list\"><foreach collection=\"q.managerEmail\" item=\"s\">#{s}</foreach></select>"), List.of());
    eq(where.stillMissing("<select id=\"list\"><bind name=\"k\" value=\"'%' + managerEmail + '%'\"/>LIKE #{k}</select>"), List.of());
    FixFile far = file("Far.xml", head + gap + "  <resultMap id=\"m\">\n    <result property=\"no\"/>\n  </resultMap>\n" + gap + "  " + mapped + "\n" + gap + "</mapper>", FixSpot.Kind.SELECT, mapped);
    eq(far.shown().contains("<result property=\"no\"/>") && far.shown().length() < FixFile.HEAD + 1_000, true);
    eq(query.stillMissing("<sql id=\"cols\">A.MANAGER_EMAIL</sql><select id=\"list\">SELECT <include refid=\"x.M.cols\"/></select>"), List.of());
    eq(query.stillMissing("<sql id=\"cols\">A.B</sql><select id=\"list\">SELECT <include refid=\"cols\"/></select>" + other), List.of("managerEmail"));
    eq(dto.stillMissing("o.setManagerEmail(r.getManagerEmail());"), List.of());

    // 줄여 보낸 글을 통째로 돌려주면 파일을 덮지 않는다.
    FixFile half = file("Half.xml", head + gap.substring(0, gap.length() * 7 / 10) + save + "\n</mapper>", FixSpot.Kind.UPDATE, save);
    AiEdits.Result r = half.apply("```xml\n" + half.shown() + "\n" + "<!-- 더 -->\n".repeat(800) + "```");
    eq(r.text().equals(half.text()) && r.applied() == 0 && r.failed().size() == 1, true);
    omitted();
    edits();
    System.out.println("FixFileCheck 통과");
  }

  /** 아래 줄을 설명하는 주석은 줄임이 아니고, 없어진 줄을 대신하는 주석은 새 줄 위에 있어도 줄임이다. */
  private static void omitted() {
    String load = "async function load() {\n  const params = { ...search.value, page: 1 }\n  const res = await getList(params)\n  rows.value = res.data\n}";
    String call = "  const res = await getList({ ...search.value, size: 10 })\n  rows.value = res.data\n}";
    for (String note : List.of("const params = { ...search.value, page: 1 }", "검색 조건을 그대로 넘긴다", "조회 중...", "검색 조건(...search)을 그대로 보낸다")) eq(AiEdits.omitted(load, "async function load() {\n  // " + note + "\n" + call), false);
    eq(AiEdits.omitted(load, load.replace("  rows.value = res.data\n", "  // rows.value = res.data\n")), false);
    String fold = "function load() {\n  if (form.value.id) {\n    call({ id: form.value.id, all: 1 })\n  } else {\n    call({ page: 1, all: 1 })\n  }\n}";
    for (String note : List.of("다른 조건은 서버에서 처리", "id 가 있으면 함께 전달, 나머지는 페이지 조건")) eq(AiEdits.omitted(fold, "function load() {\n  // " + note + "\n  call(form.value, all)\n}"), false);
    String save = "function save(row) {\n  form.value.no = row.no\n  form.value.qty = row.qty\n  form.value.amt = row.amt\n  send(form.value)\n}";
    for (String note : List.of("기존 값 유지", "기존 조건", "나머지 필드", "나머지는 그대로", "값 설정은 그대로", "값 매핑 ...", "이하 생략", "다른 필드", "keep the rest", "same as before")) eq(AiEdits.omitted(save, "function save(row) {\n  // " + note + "\n  form.value.use = row.use\n  send(form.value)\n}"), true);
    // 줄임표 노릇을 하는 기호. 길게 이은 것은 구분선이다.
    for (String note : List.of("⋮", ":", "…", "· · ·")) eq(AiEdits.omitted(save, "function save(row) {\n  // " + note + "\n  send(form.value)\n}"), true);
    eq(AiEdits.omitted(save, "// ::::::::::::::::::::\n" + save), false);
    // 함수마다 같은 줄로 끝나도, 줄임표 자리에 있던 마지막 함수가 빠지지 않는다.
    String two = "const a = () => {\n  one()\n  search()\n}\n\nconst b = () => {\n  two()\n  search()\n}\n\nend()\n";
    eq(AiEdits.omitted(two, "const a = () => {\n  one(1)\n  search()\n}\n\n// 기존 코드 유지\n\nend()\n"), true);
  }

  private static String asked(FixFile f) { return FixFile.prompt("이메일", "", "", List.of(f), List.of(), f).user(); }

  private static FixFile file(String path, String text, FixSpot.Kind kind, String source) {
    FixSpot spot = new FixSpot(kind, path, "", FixSpot.Side.NONE, Set.of(), source, 0);
    return new FixFile(path, text, List.of(new FixFile.Point(spot, "필드 추가", List.of("managerEmail"), List.of())));
  }

  private static void eq(Object now, Object want) {
    if (!now.equals(want)) throw new AssertionError(now + " ≠ " + want);
  }

  private static String change(String search, String to) { return "<<<<<<< SEARCH\n" + search + "\n=======\n" + to + "\n>>>>>>> REPLACE\n"; }

  /** SEARCH 의 끝줄이 문장 부호를 빠뜨린 묶음과, 넣지 못한 묶음을 보이는 모양. */
  private static void tails() {
    String js = "const pick = (row) => {\n  open(row);\n};\n\nconst list = [\n  a,\n];\nuse(() => {\n  go();\n});\n";
    AiEdits.Result r = AiEdits.apply(js, change("const pick = (row) => {\n  open(row);\n}", "const pick = (row) => {\n  if (!row) return;\n  open(row);\n}"));
    eq(r.text(), js.replace("  open(row);", "  if (!row) return;\n  open(row);"));
    eq(r.failed(), List.of());
    // REPLACE 가 부호를 적었으면 두 번 붙이지 않는다.
    eq(AiEdits.apply(js, change("const list = [\n  a,\n]", "const list = [\n  a,\n  b,\n];")).text(), js.replace("  a,\n", "  a,\n  b,\n"));
    eq(AiEdits.apply(js, change("use(() => {\n  go();\n}", "use(() => {\n  go(1);\n}")).text(), js.replace("go()", "go(1)"));
    eq(AiEdits.apply(js, change("const list = [\n  a,\n]", "")).text(), js.replace("const list = [\n  a,\n];", ""));
    // 같은 자리가 둘이거나 끝줄이 주석이면 짐작하지 않는다.
    eq(AiEdits.apply("f(\n  a\n);\nf(\n  a\n);\n", change("f(\n  a\n", "f(\n  b\n")).failed().size(), 1);
    eq(AiEdits.apply(js, change("const list = [\n  a,\n]", "const list = [\n  a,\n] // 목록")).failed().size(), 1);
    // 넣지 못한 묶음은 그대로인 줄을 한 번만 적는다.
    String shown = AiEdits.unmarked("```js\n" + change("f() {\n  a();\n  c();\n}", "f() {\n  b();\n  c();\n  d();\n}") + "```");
    eq(shown, "```diff\n  f() {\n-   a();\n+   b();\n    c();\n+   d();\n  }\n```");
    eq(AiEdits.signed(shown.replaceAll("```.*\n?", "")), true);
    eq(AiEdits.signed("  a();\n  b();"), false);
  }

  /** 다시 물은 답에 앞 답의 묶음 더하기, 조각을 넣을 때의 들여쓰기. */
  private static void edits() {
    String text = "package a;\n\nimport java.util.List;\n\nclass A {\n  private B b;\n\n  int save() {\n    return b.save();\n  }\n\n  int close() {\n    return b.close();\n  }\n}\n";
    String add = change("import java.util.List;", "import java.util.List;\nimport java.util.Map;");
    String field = change("  private B b;", "  private B b;\n  private C c;");
    String bad = change("    return b.save(1);", "    c.log();\n    return b.save();");
    String good = change("    return b.save();", "    c.log();\n    return b.save();");
    String first = add + field + bad;
    AiEdits.Result e = AiEdits.apply(text, first);
    eq(e.failed().size(), 1);
    // 못 넣은 묶음만 다시 쓴 답이면 앞의 묶음이 남는다.
    String both = AiEdits.together(first, good, e.failed());
    eq(AiEdits.apply(text, both), new AiEdits.Result(text.replace("List;\n", "List;\nimport java.util.Map;\n").replace("b;\n", "b;\n  private C c;\n").replace("    return b.save", "    c.log();\n    return b.save"), 3, List.of()));
    // 묶음을 통째로 적은 failed 도 같다.
    eq(AiEdits.together(first, good, List.of(bad)), both);
    // 못 넣은 것을 빠뜨린 답이면 그 묶음을 버리지 않는다. 다르게 고쳐 쓴 것은 고친 것이다.
    eq(AiEdits.apply(text, AiEdits.together(first, field, e.failed())).failed().size(), 1);
    eq(AiEdits.apply(text, AiEdits.together(first, change("    return b.close();", "    c.end();\n    return b.close();"), e.failed())).failed().size(), 0);
    // 모두 다시 쓴 답이나 묶음이 없는 답은 그대로다.
    eq(AiEdits.together(first, add + field + good, e.failed()), add + field + good);
    eq(AiEdits.together(first, "그대로", e.failed()), "그대로");
    // 다시 쓴 묶음은 두 번 넣지 않는다. 같은 줄에 다르게 더한 것도 다시 쓴 것이다.
    eq(AiEdits.apply(text, AiEdits.together(first, change("  private B b;", "  private B b;\n  private final C c;") + good, e.failed())).text().contains("private C c;"), false);
    eq(AiEdits.apply(text, AiEdits.together(first, change("import java.util.List;", "import java.util.List;\nimport java.util.Map;") + good, e.failed())).applied(), 3);
    // 두 쿼리에 같은 줄을 더하다 하나만 못 넣었으면, 그것만 다시 쓴 답이 앞의 것을 지우지 않는다. 설명은 묶음 앞에 남는다.
    String cond = "   AND A.USE_YN = 'Y'";
    String list = change(" WHERE A.NO = 1", " WHERE A.NO = 1\n" + cond);
    String count = change(" WHERE A.NO = 2", " WHERE A.NO = 2\n" + cond);
    String again = AiEdits.together("`selectList`\n```xml\n" + list + "```\n`selectCount`\n" + change(" WHERE A.X = 2", " WHERE A.X = 2\n" + cond), "`selectCount`\n" + count, List.of(" WHERE A.X = 2\n"));
    eq(again.contains("`selectList`\n" + list) && again.endsWith("`selectCount`\n" + count), true);
    eq(again.contains("A.X = 2"), false);
    eq(AiEdits.together(list + change(" WHERE A.X = 2", " WHERE A.X = 2\n" + cond), count, List.of(" WHERE A.X = 2\n")).contains("A.NO = 1"), true);
    // 설명에 다른 영문 낱말이 있거나 파일 이름만 적었어도 같은 곳이다. 앞에서 넣은 다른 쿼리의 묶음은 남는다.
    for (String say : List.of("`A.xml` 의 `selectCount`: SEARCH 를 원본과 같게 고쳤습니다.", "`A.xml`", "")) {
      String fixed = AiEdits.together("`A.xml` 의 `selectList`: useYn 조건\n" + list + "`A.xml` 의 `selectCount`: 건수에도 useYn 조건\n" + change(" WHERE A.X = 2", " WHERE A.X = 2\n" + cond), say + "\n" + count, List.of(" WHERE A.X = 2\n"));
      eq(fixed.contains(list) && !fixed.contains("A.X = 2") && fixed.endsWith(count), true);
    }
    // 같은 SEARCH 로 여러 파일을 고쳤으면 다시 쓴 것 하나만 바꾼다.
    String port = "  int a();";
    String mapper = "매퍼에\n" + change(port, port + "\n  int b();");
    String wrong = change("  int x();", port + "\n  int d();");
    eq(AiEdits.together(mapper + "서비스에\n" + change(port, port + "\n  int c();") + "구현체에\n" + wrong, "서비스에\n" + change(port, port + "\n  int c();") + "구현체에\n" + change("  int y();", "  int y();\n  int d();"), List.of("  int x();\n")).contains(mapper), true);

    // 묶음 없이 쓴 코드도 다시 쓰지 않았으면 있던 차례대로 남고, 다시 썼거나 못 넣은 것은 옮기지 않는다.
    String code = "`B.java` 의 `close`\n```java\nvoid close() {\n  end();\n}\n```\n";
    for (String all : List.of(add + code + bad, code + bad, add + bad + code)) {
      String kept = AiEdits.together(all, good, List.of(bad));
      eq(kept.contains(code) && kept.contains(good) && !kept.contains(bad) && kept.contains(add) == all.contains(add), true);
    }
    eq(AiEdits.together(code + bad, good + code.replace("end();", "end(1);"), List.of(bad)).contains("  end();"), false);
    eq(AiEdits.together(code + bad, good, List.of(bad, "void close() {\n  end();\n}")), good);
    // 두 파일에 같은 줄을 더하고 못 들어간 파일만 코드로 다시 썼으면, 다른 파일의 묶음은 남긴다. 두 파일을 다 다시 썼으면 둘 다 뺀다.
    String nm = "  private String nm;";
    String other = change("  int x;", "  int x;\n" + nm);
    String pair = "`ADto.java`\n" + change("  int a;", "  int a;\n" + nm) + "`BDto.java`\n" + other;
    String redo = "`BDto.java`\n```java\n" + nm + "\n```\n";
    String kept = AiEdits.together(pair, redo, List.of(other));
    eq(kept.contains("  int a;"), true);
    eq(kept.contains("  int x;"), false);
    eq(AiEdits.together(pair, "`ADto.java`\n```java\n" + nm + "\n```\n" + redo, List.of(other)).contains("SEARCH"), false);
    eq(AiEdits.together("`ADto.java`\n```java\n" + nm + "\n```\n" + "`BDto.java`\n" + other, redo, List.of(other)).contains("ADto.java"), true);
    // 줄바꿈 없는 빈칸만 있는 줄도 빈 줄이다.
    String gap = "package a;\nclass A {\n  int a() {\n    int n = 0;\n\n    n = b();\n\n    return n;\n  }\n}\n";
    String body = "    int n = 0;\n\n    n = b();\n\n    return n;";
    String to = gap.replace("b()", "c()");
    eq(AiEdits.apply(gap, change(body.replace("\n\n", "\n\u00a0\n"), body.replace("b()", "c()"))).text(), to);
    eq(AiEdits.apply(gap.replace("0;\n\n", "0;\n\u00a0\n"), change(body, body.replace("b()", "c()"))).text().replace("\u00a0", ""), to);

    // 첫 줄이 더 깊은 조각도 뒤의 줄이 밀리지 않는다. 자바 · 매퍼가 아니면 앞의 규칙 그대로다.
    String java = "package a;\n\n/**\n * A\n */\n@X(\"a\")\nclass A {\n  int a;\n}\n";
    eq(AiEdits.put(java, " * A\n */\n@X(\"a\")\nclass A {", " * A\n */\n@X(\"b\")\nclass A {"), java.replace("\"a\"", "\"b\""));
    eq(AiEdits.put(java.replace("class A", "    class A"), "  int a;\n}", "  long a;\n}"), java.replace("class A", "    class A").replace("int a", "long a"));
    // 문자열 안만 다른 조각은 같은 것이 아니고, 빈 줄만 다른 조각도 같은 것이 아니다.
    eq(AiEdits.put(java, "@X(\"a \")", "@X(\"a \")") == null, true);
    eq(AiEdits.put(java, "@X(\"a\")\n\nclass A {", "x") == null, true);
    // 탭으로 들여쓴 소스에 빈칸으로 적은 답: 안 바꾼 줄은 그대로, 새 줄은 탭으로.
    // 탭을 쓰는 파일에는 빈칸 4개씩을 탭으로 바꾼다. SQL 은 첫 단계만 바꾸고, 줄 맞춤뿐인 것은 그대로 둔다.
    eq(AiEdits.indented("void a() {\n    if (b) {\n        c();\n    }\n}", "", "\t"), "void a() {\n\t\tif (b) {\n\t\t\tc();\n\t\t}\n\t}");
    eq(AiEdits.indented("<select>\n    SELECT A\n         , B\n</select>", "", "\t", 1), "<select>\n\t\tSELECT A\n\t\t     , B\n\t</select>");
    eq(AiEdits.indented("<if>\n   AND A = 1\n</if>", "", "\t"), "<if>\n\t   AND A = 1\n\t</if>");
    String tab = "package a;\nclass A {\n\tvoid a() {\n\t\tb();\n\t}\n}\n";
    eq(AiEdits.apply(tab, change("    void a() {\n        b();\n    }", "    void a() {\n        if (c) {\n            b();\n        }\n    }")).text(), tab.replace("\t\tb();\n", "\t\tif (c) {\n\t\t\tb();\n\t\t}\n"));
    // SEARCH 의 첫 줄보다 덜 들여쓴 새 줄.
    eq(AiEdits.apply(tab, change("  b();", "if (c)\n  b();")).text(), tab.replace("\t\tb();\n", "\tif (c)\n\t\tb();\n"));
  }
}
