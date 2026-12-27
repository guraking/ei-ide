package ei.db.mybatis;

import java.util.List;
import java.util.Map;
import java.util.Set;

/** 답에서 새 파일 찾기 점검. */
public final class AnswerNewCheck {
  private static final String VUE = "<template>\n  <p>{{ nm }}</p>\n</template>\n<script setup>\nimport { ref } from 'vue'\nconst nm = ref('')\n</script>";
  private static final String JAVA = "package a.b.plant.dto;\n\nimport lombok.Data;\n\n/** 공장. */\n@Data\npublic class PlantDto {\n  private String plantCd;\n}";
  private static final String XML = "<?xml version=\"1.0\"?>\n<mapper namespace=\"a.b.plant.mapper.PlantMapper\">\n  <select id=\"selectList\">SELECT 1 FROM DUAL</select>\n</mapper>";

  public static void main(String[] args) {
    eq(paths("설명\n새 파일: web/src/views/plant/PlantList.vue\n" + code("vue", VUE)), "[web/src/views/plant/PlantList.vue]");
    eq(paths("### 1. **새 파일:** `web\\src\\api\\plant.js`\n\n" + code("js", "export const a = 1")), "[web/src/api/plant.js]");
    // 경로를 안 적은 자바 · 매퍼는 패키지와 namespace 로 안다.
    eq(paths(code("java", JAVA) + code("xml", XML)), "[a/b/plant/dto/PlantDto.java, PlantMapper.xml]");
    // 한 줄에 붙여 쓴 어노테이션, 파일 이름은 public 인 것의 이름. 주석 속의 낱말은 이름이 아니다.
    eq(paths(code("java", "package a.b;\n\n@Data @Table(name = \"PLANT(A)\") public class PlantVo {\n}")), "[a/b/PlantVo.java]");
    eq(paths(code("java", "package a.b;\n\nclass Row {\n}\n\npublic sealed interface Plant permits Row {\n}")), "[a/b/Plant.java]");
    eq(paths(code("java", "package a.b;\n\n/**\n * 공장\n class 설명 x\n */\nclass Row {\n}\n\nclass Cell {\n}")), "[a/b/Row.java]");
    eq(paths(code("java", "package a.b;\n\n@Data")), "[]");
    // 소제목이나 맨 위 주석에만 적은 이름
    eq(paths("### 화면 (`PlantList.vue`)\n" + code("vue", VUE)), "[PlantList.vue]");
    eq(paths(code("js", "// src/api/plant.js\nimport request from '@/utils/request'\nexport const a = 1")), "[src/api/plant.js]");
    // 어느 파일인지 모르거나 일부만 쓴 코드
    eq(paths("`A.vue` 와 `B.vue` 입니다.\n" + code("vue", VUE)), "[]");
    eq(paths("`ReceiptService.java` 의 list 입니다.\n" + code("java", "public List<A> list() { return null; }")), "[]");
    eq(paths("`ReceiptMapper.xml`\n" + code("xml", "<select id=\"selectList\">SELECT 1 FROM DUAL</select>")), "[]");
    eq(paths("새 파일: a/B.vue\n```vue\n<template>"), "[]");
    // 앞 블록의 경로를 뒤 블록에 쓰지 않는다.
    eq(paths("새 파일: a/B.vue\n" + code("vue", VUE) + "쓰는 법\n" + code("bash", "npm run dev")), "[a/B.vue]");

    // package 도 파일 이름도 없는 클래스는 클래스 이름으로 안다. 메서드 · 필드만 쓴 것은 새 파일이 아니다.
    String bare = "/** 공장 */\nimport lombok.Data;\n\n@Data\npublic class PlantVO {\n  private String plantCd;\n}";
    eq(paths("새로 만들었습니다.\n" + code("java", bare)), "[PlantVO.java]");
    eq(paths("`src/main/java/a/PlantVO.java`\n" + code("java", bare)), "[src/main/java/a/PlantVO.java]");
    eq(paths("`StockVO.java` 와 같은 모양입니다.\n" + code("java", bare)), "[PlantVO.java]");
    eq(paths(code("java", "private String plantCd;\n\npublic class Row {\n}")), "[]");
    eq(paths(code("ts", "interface Plant {\n  cd: string\n}")), "[]");
    String jsp = "<%@ page contentType=\"text/html; charset=UTF-8\"%>\n<html>\n<body>공장</body>\n</html>";
    eq(paths("새 파일: WEB-INF/jsp/plant/plantList.jsp\n" + code("jsp", jsp)), "[WEB-INF/jsp/plant/plantList.jsp]");
    eq(paths("**plantList.jsp**\n" + code("jsp", jsp)), "[plantList.jsp]");

    // 새로 만들어 달라는 질문
    for (String q : List.of("설비 이력 VO 신규로 만들어줘", "신규 메뉴 만들어줘", "공장 화면 하나 만들어줘", "새 팝업 필요해", "조회 API 새로 만들어줘", "주문 dto 생성해줘")) eq(q + AnswerNew.wanted(q), q + true);
    for (String q : List.of("속도 개선해줘", "새로고침 버튼 화면에 넣어줘", "등록자 칼럼 추가해줘", "엑셀 다운로드 기능 추가해줘", "이 화면 에러 고쳐줘")) eq(q + AnswerNew.wanted(q), q + false);

    // 이름 없는 새 화면: 스스로 적은 이름, 없거나 받은 파일의 이름이면 AI 에게 묻는다(?). 고쳐 달라는 질문이면 원본을 고친 것이다.
    AnswerWhole.Source list = new AnswerWhole.Source("PlantList.vue", "/p/web/views/PlantList.vue", VUE, false);
    String named = "<template>\n  <p>{{ nm }}</p>\n</template>\n<script>\nexport default {\n  name: 'PlantHist',\n  data() { return { nm: '' } }\n}\n</script>";
    String ask = "공장 이력 화면 신규로 만들어줘";
    eq(names(code("vue", named), ask, list), "[PlantHist.vue]");
    eq(names(code("vue", named.replace("PlantHist", "PlantList")) + code("vue", VUE) + code("jsp", jsp), ask, list), "[?, ?, ?]");
    eq(names(code("tsx", "import React from 'react'\nconst PlantHist = () => <p/>\nexport default PlantHist"), ask, list), "[PlantHist.tsx]");
    eq(names(code("vue", VUE), "정렬되게 해줘", list), "[]");
    eq(names("새 팝업 컴포넌트입니다.\n" + code("vue", VUE), "정렬되게 해줘", list), "[?]");
    eq(names("**PlantHist.vue**\n" + code("vue", VUE) + code("java", JAVA), ask, list), "[]");
    // AI 가 적은 이름을 코드 위에 적는다. 있는 파일이면 새 파일이라고 하지 않는다.
    eq(AnswerNew.paths("1) `src/views/PlantHist.vue`\n2) src/api/plant.js", 2), List.of("src/views/PlantHist.vue", "src/api/plant.js"));
    eq(AnswerNew.paths("src/views/PlantHist.vue", 2), List.of());
    eq(AnswerNew.paths("a/B.vue\na/B.vue", 2), List.of());
    eq(paths(AnswerNew.named("화면입니다.\n" + code("vue", VUE), Map.of(VUE, "views/PlantHist.vue"), List.of(list))), "[views/PlantHist.vue]");
    eq(AnswerNew.named("화면입니다.\n" + code("vue", VUE), Map.of(VUE, "views/PlantList.vue"), List.of(list)).contains("새 파일"), false);

    // 이름 없이 필드 · getter 만 적은 새 VO 는 다른 VO 의 것이 아니다.
    String fields = "private String plantCd;\nprivate String regId;";
    String getter = "public String getRegId() {\n  return regId;\n}";
    eq(AnswerNew.homeless(fields, "필드입니다.", "공장 VO 신규로 만들어줘"), true);
    eq(AnswerNew.homeless(getter, "", "공장 VO 신규로 만들어줘"), true);
    eq(AnswerNew.homeless(fields, "<p>PlantVO 에 추가합니다.</p>", "공장 VO 신규로 만들어줘"), false);
    eq(AnswerNew.homeless(fields, "필드입니다.", "등록자 조건 추가해줘"), false);
    eq(AnswerNew.homeless("public int count() {\n  return 0;\n}", "", "공장 VO 신규로 만들어줘"), false);

    // 새 파일은 비슷한 원본을 고친 것으로 보지 않는다.
    AnswerWhole.Source sample = new AnswerWhole.Source("StockList.vue", "/p/StockList.vue", VUE.replace("nm", "stockNm").replace("<p>", "<p class=\"a\" @click=\"go\">"), false);
    AnswerWhole.Source mapper = new AnswerWhole.Source("StockMapper.xml", "/p/StockMapper.xml", XML.replace("Plant", "Stock").replace("SELECT 1", "SELECT 1, a.STOCK_NM"), false);
    String both = "새 파일: a/PlantList.vue\n" + code("vue", VUE) + "새 파일: a/PlantMapper.xml\n" + code("xml", XML);
    eq(AnswerWhole.of(both, List.of(sample, mapper), "", Set.copyOf(AnswerNew.of(both).keySet())).lost(), List.of());

    // 새 파일에서 틀린 것
    eq(AnswerLoss.of("PlantList.vue", "", VUE), List.of());
    eq(AnswerLoss.of("PlantList.vue", "", VUE.replace("{ ref }", "{ computed }").replace("{{ nm }}", "{{ nm }} {{ cnt }}")), List.of("import 가 없는 이름: ref", "script 에 없는데 화면에서 쓰는 이름: cnt"));
    eq(AnswerLoss.of("PlantDto.java", "", JAVA), List.of());
    eq(AnswerLoss.broken("PlantDto.java " + AnswerLoss.of("PlantDto.java", "", JAVA + "\n}").get(0)), true);

    // 아직 만들지 않은 새 파일을 이어서 고친다.
    AnswerWhole.Source made = new AnswerWhole.Source("PlantMapper.xml", "/p/PlantMapper.xml", XML, true);
    AnswerWhole.Result r = AnswerWhole.of("`PlantMapper.xml`\n<<<<<<< SEARCH\n<select id=\"selectList\">SELECT 1 FROM DUAL</select>\n=======\n<select id=\"selectList\">SELECT 1, 2 AS B FROM DUAL</select>\n>>>>>>> REPLACE", List.of(made, mapper), "");
    eq(r.failed(), List.of());
    eq(r.lost(), List.of());
    eq(r.after().get(0).contains("2 AS B"), true);

    // 파일을 통째로 다시 쓴 답: 끼운 글이 없으면 고치기 전 글은 끝 줄바꿈만 다른 원본 전체다.
    AnswerWhole.Source page = new AnswerWhole.Source("PlantList.vue", "/p/PlantList.vue", VUE + "\n", false);
    AnswerWhole.Result all = AnswerWhole.of("`PlantList.vue`\n" + code("vue", VUE.replace("<p>{{ nm }}</p>", "<b>{{ nm }}</b>\n  <i>공장</i>")), List.of(page), "");
    eq(all.pieces().size(), 1);
    eq(all.after().get(0) != null || all.pieces().get(0).was().stripTrailing().equals(page.text().stripTrailing()), true);
    System.out.println("AnswerNewCheck 통과");
  }

  private static String code(String lang, String text) { return "```" + lang + "\n" + text + "\n```\n"; }

  private static String names(String answer, String question, AnswerWhole.Source source) { 
    List<String> out = new java.util.ArrayList<>(AnswerNew.nameless(answer, question, List.of(source)).values());
    out.replaceAll(n -> n.isEmpty() ? "?" : n);
    return out.toString();
  }

  private static String paths(String answer) { return List.copyOf(AnswerNew.of(answer).values()).toString(); }

  private static void eq(Object got, Object want) { if (!java.util.Objects.equals(got, want)) throw new AssertionError("got=" + got + "\nwant=" + want); }
}
