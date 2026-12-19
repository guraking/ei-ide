package ei.db.ts;

import ei.db.ai.Json;
import ei.db.ts.TsFile.Diff;
import ei.db.ts.TsFile.Row;
import ei.db.ts.TsModel.Cls;
import ei.db.ts.TsModel.Field;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * TS 작업대가 이 PC 의 AI 에 묻는 글과 받은 답을 넣는 법. 답은 빈 값을 채운 JSON 객체(AiPrompt.parseMap 으로 읽는다).
 * 작은 모델이 보기 예를 베끼지 않게 채울 키를 미리 준다. IntelliJ 에 기대지 않는다.
 */
public final class TsAi {
  private TsAi() {}

  /** 한 번에 묻는 빈 설명 수. 남은 것은 다시 누르면 이어서 묻는다. */
  public static final int COMMENT_BATCH = 60;
  /** 한 번에 묻는 짝 찾기 인터페이스 수. */
  public static final int RENAME_BATCH = 30;

  public static final String COMMENT_SYSTEM =
    "너는 자바 DTO 필드 이름을 보고 짧은 한국어 설명을 쓰는 도우미다. 설명은 명사구로 짧게(예: 부품 번호, 등록 일시, 사용 여부). " +
    "뜻을 알 수 없는 약어는 지어내지 말고 빈 문자열로 둔다. 답은 JSON 객체 하나만 쓰고 설명 텍스트는 쓰지 않는다.";

  public static final String RENAME_SYSTEM =
    "너는 자바 필드 이름과 TypeScript 프로퍼티 이름 가운데 뜻이 같은 것을 매핑하는 도우미다. 확실한 것만 매핑하고 모르면 빈 문자열로 둔다. " +
    "답은 JSON 객체 하나만 쓰고 설명 텍스트는 쓰지 않는다.";

  /** 설명이 비어 있는 필드 키(클래스 이름.JSON 이름), 최대 limit 개. enum 은 뺀다. */
  public static List<String> blankKeys(List<Cls> classes, int limit) {
    Set<String> keys = new LinkedHashSet<>();
    for (Cls c : classes) {
      if (c.isEnum()) continue;
      for (Field f : c.fields()) {
        if (f.comment() == null || f.comment().isBlank()) keys.add(c.name() + "." + f.jsonName());
        if (keys.size() >= limit) return new ArrayList<>(keys);
      }
    }
    return new ArrayList<>(keys);
  }

  /** 빈 설명 채우기 질문: 클래스마다 필드 이름 · 이미 있는 설명을 보여 주고 keys 의 빈 값을 채우게 한다. */
  public static String commentQuestion(List<Cls> classes, List<String> keys) {
    Set<String> asked = new HashSet<>();
    for (String k : keys) asked.add(k.substring(0, k.indexOf('.')));
    StringBuilder b = new StringBuilder("[클래스]\n");
    for (Cls c : classes) {
      if (c.isEnum() || !asked.contains(c.name())) continue;
      b.append(c.name());
      if (c.comment() != null && !c.comment().isBlank()) b.append("  // ").append(c.comment());
      b.append('\n');
      for (Field f : c.fields()) {
        b.append("  ").append(f.jsonName()).append(": ").append(f.type().simple());
        if (f.comment() != null && !f.comment().isBlank()) b.append("  // ").append(f.comment());
        b.append('\n');
      }
    }
    b.append("\n[할 일]\n아래 JSON 의 빈 값에 그 필드의 짧은 한국어 설명을 채워라. 키는 '클래스.필드' 이다. 위에 이미 있는 설명의 말투를 따른다.\n");
    b.append(blank(keys));
    b.append("\n모르면 빈 문자열로 둔다. 키는 바꾸지 않는다. JSON 하나만 답한다.");
    return b.toString();
  }

  /** 받은 설명을 빈 설명 자리에만 넣은 새 클래스 목록. 이미 있는 설명은 바꾸지 않는다. */
  public static List<Cls> withComments(List<Cls> classes, Map<String, String> filled) {
    if (filled.isEmpty()) return classes;
    List<Cls> r = new ArrayList<>();
    for (Cls c : classes) {
      List<Field> fields = new ArrayList<>();
      for (Field f : c.fields()) {
        String add = filled.get(c.name() + "." + f.jsonName());
        boolean blank = f.comment() == null || f.comment().isBlank();
        fields.add(blank && add != null ? new Field(f.jsonName(), f.type(), f.required(), f.asString(), TsModel.clean(add)) : f);
      }
      r.add(new Cls(c.key(), c.name(), c.typeParams(), c.parent(), fields, c.comment(), c.isEnum(), c.enumValues(), c.root()));
    }
    return r;
  }

  /** 짝 찾기에 쓸 키(인터페이스.자바 필드): 자바에만 있는 필드와 TS 에만 있는 프로퍼티가 함께 있는 인터페이스만. */
  public static List<String> renameKeys(List<Row> rows) {
    Map<String, List<String>> java = side(rows, Diff.MISSING_IN_TS, true);
    Map<String, List<String>> ts = side(rows, Diff.MISSING_IN_JAVA, false);
    List<String> keys = new ArrayList<>();
    int ifaces = 0;
    for (Map.Entry<String, List<String>> e : java.entrySet()) {
      if (!ts.containsKey(e.getKey())) continue;
      if (++ifaces > RENAME_BATCH) break;
      for (String f : e.getValue()) keys.add(e.getKey() + "." + f);
    }
    return keys;
  }

  public static String renameQuestion(List<Row> rows, List<String> keys) {
    Map<String, List<String>> java = side(rows, Diff.MISSING_IN_TS, true);
    Map<String, List<String>> ts = side(rows, Diff.MISSING_IN_JAVA, false);
    Set<String> asked = new HashSet<>();
    for (String k : keys) asked.add(k.substring(0, k.indexOf('.')));
    StringBuilder b = new StringBuilder();
    for (String iface : java.keySet()) {
      if (!asked.contains(iface)) continue;
      b.append("[").append(iface).append("]\n");
      b.append("  자바에만 있는 필드: ").append(String.join(", ", java.get(iface))).append('\n');
      b.append("  TS 에만 있는 프로퍼티: ").append(String.join(", ", ts.get(iface))).append('\n');
    }
    b.append("\n[할 일]\n아래 JSON 의 빈 값에, 같은 인터페이스의 'TS 에만 있는 프로퍼티' 가운데 그 자바 필드와 뜻이 같은 이름 하나를 채워라 ")
     .append("(예: partNm ↔ partName, regDt ↔ createdAt). 키는 '인터페이스.자바 필드' 이다.\n");
    b.append(blank(keys));
    b.append("\n뜻이 같은 것이 없으면 빈 문자열로 둔다. 한 TS 프로퍼티는 한 번만 쓴다. 키는 바꾸지 않는다. JSON 하나만 답한다.");
    return b.toString();
  }

  /** 받은 짝으로 「TS 에 없음」 · 「자바에 없음」 두 줄을 「이름만 바뀐 듯」 한 줄로 합친다. 후보에 없는 이름은 버린다. */
  public static List<Row> applyRenames(List<Row> rows, Map<String, String> pairs) {
    List<Row> r = new ArrayList<>(rows);
    Set<String> used = new HashSet<>();
    for (Map.Entry<String, String> e : pairs.entrySet()) {
      int dot = e.getKey().indexOf('.');
      if (dot < 0) continue;
      String iface = e.getKey().substring(0, dot);
      String jf = e.getKey().substring(dot + 1);
      String tf = e.getValue();
      if (!used.add(iface + "." + tf)) continue;
      Row j = find(r, iface, Diff.MISSING_IN_TS, jf, true);
      Row t = find(r, iface, Diff.MISSING_IN_JAVA, tf, false);
      if (j == null || t == null) continue;
      r.remove(t);
      r.set(r.indexOf(j), new Row(iface, jf, j.javaType(), tf, t.tsType(), Diff.RENAMED));
    }
    return r;
  }

  private static Row find(List<Row> rows, String iface, Diff diff, String name, boolean javaSide) {
    for (Row row : rows) {
      if (row.diff() == diff && row.iface().equals(iface) && (javaSide ? row.javaField() : row.tsField()).equals(name)) return row;
    }
    return null;
  }

  private static Map<String, List<String>> side(List<Row> rows, Diff diff, boolean javaSide) {
    Map<String, List<String>> r = new LinkedHashMap<>();
    for (Row row : rows) {
      if (row.diff() != diff) continue;
      r.computeIfAbsent(row.iface(), k -> new ArrayList<>()).add(javaSide ? row.javaField() : row.tsField());
    }
    return r;
  }

  private static String blank(List<String> keys) {
    StringBuilder b = new StringBuilder("{");
    for (int k = 0; k < keys.size(); k++) {
      if (k > 0) b.append(",\n ");
      b.append(Json.quote(keys.get(k))).append(": \"\"");
    }
    return b.append('}').toString();
  }
}
