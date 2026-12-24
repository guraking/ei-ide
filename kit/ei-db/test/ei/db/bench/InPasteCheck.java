package ei.db.bench;

import ei.db.DbKind;

/** 엑셀 값 → IN 조건 자체 점검: java -cp out:test-out ei.db.bench.InPasteCheck */
public class InPasteCheck {
  static void eq(Object a, Object b) { if (!java.util.Objects.equals(a, b)) throw new AssertionError("\n" + a + "\n!=\n" + b); }

  /** doc 의 | 자리에 커서를 두고 붙여 넣은 뒤의 글. */
  static String run(String doc, String pasted, DbKind kind, boolean xml) {
    int caret = doc.indexOf('|');
    String d = doc.substring(0, caret) + doc.substring(caret + 1);
    InPaste.Edit e = InPaste.edit(d, caret, pasted, kind, xml);
    return d.substring(0, e.start()) + e.text() + d.substring(e.end());
  }

  static String ora(String doc, String pasted) { return run(doc, pasted, DbKind.ORACLE, false); }

  static void fails(String doc, String pasted) {
    try {
      ora(doc, pasted);
    } catch (IllegalArgumentException ok) {
      return;
    }
    throw new AssertionError("실패해야 한다: " + doc);
  }

  public static void main(String[] args) {
    String ab = "A\r\nB\r\n";
    eq(ora("   AND A.PART_NO|", "00123\r\n00456\r\n00123\r\nAB-789\r\n"), "   AND A.PART_NO IN ('00123', '00456', 'AB-789')");
    eq(ora("AND A.PART_NO|", "123\n456"), "AND A.PART_NO IN ('123', '456')");
    // 커서가 낱말 앞 · 안 · 뒤 빈칸
    eq(ora("AND |A.PART_NO\n", ab), "AND A.PART_NO IN ('A', 'B')\n");
    eq(ora("AND A.PA|RT_NO\n", ab), "AND A.PART_NO IN ('A', 'B')\n");
    eq(ora("AND A.PART_NO  |\n", ab), "AND A.PART_NO IN ('A', 'B')\n");
    // 이미 쓴 NOT · IN · 괄호
    eq(ora("AND A.PART_NO IN |", ab), "AND A.PART_NO IN ('A', 'B')");
    eq(ora("AND A.PART_NO in (|)\n AND 1 = 1", ab), "AND A.PART_NO IN ('A', 'B')\n AND 1 = 1");
    eq(ora("AND A.PART_NO NOT IN|", ab), "AND A.PART_NO NOT IN ('A', 'B')");
    fails("AND A.PART_NO IN (|'X')", ab);
    // 칼럼이 없는 자리
    eq(ora("WHERE |", ab), "WHERE COL IN ('A', 'B')");
    eq(ora("WHERE 1 = 1 AND|", ab), "WHERE 1 = 1 AND COL IN ('A', 'B')");
    eq(ora("SELECT A\n|", ab), "SELECT A\nCOL IN ('A', 'B')");
    eq(ora("|", ab), "COL IN ('A', 'B')");
    eq(ora("AND X = #{partNo}|", ab), "AND X = #{partNo} COL IN ('A', 'B')");
    eq(ora("AND TRIM(A.PART_NO)|", ab), "AND TRIM(A.PART_NO) IN ('A', 'B')");
    eq(ora("AND A.PIN|", ab), "AND A.PIN IN ('A', 'B')");
    eq(ora("AND A.\"part_no\"|", ab), "AND A.\"part_no\" IN ('A', 'B')");
    // 두 칼럼
    eq(ora("AND (A.PART_NO, A.REV)|", "1\tA\n2\tB"), "AND (A.PART_NO, A.REV) IN (('1', 'A'), ('2', 'B'))");
    eq(ora("AND PART_NO, REV|", "1\tA"), "AND (PART_NO, REV) IN (('1', 'A'))");
    eq(ora("AND PART_NO|", "1\tA"), "AND (PART_NO, COL2) IN (('1', 'A'))");
    eq(ora("SELECT A, B|", ab), "SELECT A, B IN ('A', 'B')");
    fails("AND (A, B)|", ab);
    fails("AND A|", " \r\n\t\r\n");
    InPaste.Edit gap = InPaste.edit("A, B", 4, "1\t\n2\tX\n", DbKind.ORACLE, false);
    eq(gap.blanks(), 1);
    eq(gap.named(), true);
    // 엑셀 셀 안 줄바꿈 · 앞뒤 공백(U+00A0) · 작은따옴표. 값 안의 겹친 공백은 그대로 둔다.
    eq(ora("X|", "\"A\nB\"\n\u00A0C  D \nO'K"), "X IN ('A B', 'C  D', 'O''K')");
    // 매퍼: CDATA 밖에서만 엔티티
    eq(run("<if test=\"a\">AND X|</if>", "A&B\n<C>", DbKind.ORACLE, true), "<if test=\"a\">AND X IN ('A&amp;B', '&lt;C>')</if>");
    eq(run("<![CDATA[ a ]]> <![CDATA[ AND X| ]]>", "A&B", DbKind.ORACLE, true), "<![CDATA[ a ]]> <![CDATA[ AND X IN ('A&B') ]]>");
    // 한도: 1000 까지는 하나, 넘으면 Oracle 만 나눈다
    StringBuilder many = new StringBuilder();
    for (int i = 1; i <= 1000; i++) many.append("P").append(i).append("\r\n");
    eq(ora("AND X|", many.toString()).contains(" OR "), false);
    many.append("P1001\r\n");
    String split = ora("\tAND X|", many.toString());
    eq(split.startsWith("\tAND (X IN ('P1', "), true);
    eq(split.endsWith("\n\t        OR X IN ('P1001'))"), true);
    eq(ora("AND X NOT|", many.toString()).endsWith("\n        AND X NOT IN ('P1001'))"), true);
    eq(run("AND X|", many.toString(), DbKind.POSTGRES, false).contains(" OR "), false);
    System.out.println("InPasteCheck OK");
  }
}
