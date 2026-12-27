package ei.db.mybatis;

import java.util.List;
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

  private static String paths(String answer) { return List.copyOf(AnswerNew.of(answer).values()).toString(); }

  private static void eq(Object got, Object want) { if (!java.util.Objects.equals(got, want)) throw new AssertionError("got=" + got + "\nwant=" + want); }
}
