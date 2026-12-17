package ei.db.ai;

import ei.db.DbKind;
import ei.db.bench.Examples;

import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** AI 도우미 순수 논리 자체 점검: JSON · 스트림 조각 · 예제 이름 짝 바꾸기 · 엔진 기록 · 빈 포트. */
public class AiCheck {
  static void eq(Object a, Object b) { if (!java.util.Objects.equals(a, b)) throw new AssertionError("\n" + a + "\n!=\n" + b); }

  public static void main(String[] args) throws IOException {
    // JSON: 객체 · 배열 · 이스케이프 · 숫자 · 참거짓, 틀린 글은 예외.
    Object j = Json.parse("{\"a\":[1,2.5,{\"b\":\"줄\\n\\\"따옴\\\" \\u0041\"}],\"t\":true,\"n\":null}");
    eq(Json.string(j, "a", 2, "b"), "줄\n\"따옴\" A");
    eq(Json.at(j, "a", 1), 2.5);
    eq(Json.at(j, "t"), Boolean.TRUE);
    eq(Json.at(j, "a", 9), null);
    eq(Json.parse(Json.quote("탭\t\u0001끝\\")), "탭\t\u0001끝\\");
    for (String bad : List.of("{", "{\"a\" 1}", "[1,]x", "\"끝없음", "{\"a\":\"\\u12\"}")) {
      try {
        Json.parse(bad);
        throw new AssertionError("틀린 JSON 을 받았습니다: " + bad);
      }
      catch (IllegalArgumentException expected) {
        // 기대한 대로
      }
    }

    // 스트림 조각: 생각 글 · 답 글 · 빈 조각 · 끝 표시 · 오류.
    eq(AiChat.piece("data: {\"choices\":[{\"delta\":{\"reasoning_content\":\"음\"}}]}"), new AiChat.Piece(true, "음"));
    eq(AiChat.piece("data: {\"choices\":[{\"delta\":{\"content\":\"SELECT\"}}]}"), new AiChat.Piece(false, "SELECT"));
    eq(AiChat.piece("data: {\"choices\":[{\"delta\":{\"role\":\"assistant\",\"content\":null}}]}"), null);
    eq(AiChat.piece("data: [DONE]"), null);
    eq(AiChat.piece(": ping"), null);
    try {
      AiChat.piece("data: {\"error\":{\"message\":\"글 칸을 넘었습니다\"}}");
      throw new AssertionError("오류 조각을 넘겼습니다");
    }
    catch (IllegalStateException expected) {
      eq(expected.getMessage(), "글 칸을 넘었습니다");
    }

    // 예제 이름: 대문자 테이블 · 칼럼만, 문자열 · 주석 · 함수 · 값 자리 · 소문자 별칭 · SQL 낱말은 뺀다.
    String ex = """
        SELECT o.ORDER_ID
             , COUNT(*) AS CNT  -- ORDERS 건수
             , NVL(o.AMT, 0) AS AMT
          FROM ORDERS o, CUSTOMER c
         WHERE o.CUST_ID = c.CUST_ID(+)
           AND o.STATUS = 'ORDERS'
           AND o.ORDER_DT >= :FROM_DT
         GROUP BY o.ORDER_ID, o.AMT""";
    eq(AiPrompt.names(ex), List.of("ORDER_ID", "CNT", "AMT", "ORDERS", "CUSTOMER", "CUST_ID", "STATUS", "ORDER_DT"));

    // 짝 바꾸기: 내 테이블 · 칼럼에 있는 이름으로만, 글자 그대로 바꾼다. 주석 · 문자열 · 값 자리는 그대로.
    Map<String, String> pairs = AiPrompt.parseMap("이렇게 바꿉니다:\n```json\n{\"ORDERS\":\"tb_order\",\"ORDER_ID\":\"ORD_NO\",\"CUST_ID\":\"CUST_NO\"," +
                                                  "\"CUSTOMER\":\"TB_CUST\",\"AMT\":\"없는칼럼\",\"FROM_DT\":\"ORD_DT\"}\n```");
    AiPrompt.Mapped m = AiPrompt.apply(ex, pairs, Set.of("TB_ORDER", "ORD_NO", "CUST_NO", "TB_CUST", "ORD_DT"));
    eq(m.sql(), """
        SELECT o.ORD_NO
             , COUNT(*) AS CNT  -- ORDERS 건수
             , NVL(o.AMT, 0) AS AMT
          FROM TB_ORDER o, TB_CUST c
         WHERE o.CUST_NO = c.CUST_NO(+)
           AND o.STATUS = 'ORDERS'
           AND o.ORDER_DT >= :FROM_DT
         GROUP BY o.ORD_NO, o.AMT""");
    eq(m.skipped(), Map.of("AMT", "없는칼럼", "FROM_DT", "ORD_DT"));
    eq(AiPrompt.parseMap("JSON 아님"), Map.of());
    eq(AiPrompt.parseMap("{깨짐"), Map.of());

    // 모든 예제에서 이름 뽑기 · 빈 짝 바꾸기가 예외 없이 원문을 그대로 둔다.
    for (Examples.Example e : Examples.ALL) {
      for (DbKind k : DbKind.values()) {
        String sql = e.sql(k);
        AiPrompt.names(sql);
        eq(AiPrompt.apply(sql, Map.of(), Set.of()).sql(), sql);
      }
    }

    // 비슷한 예제: 띄어쓰기 · 낱말 끝이 달라도 찾고, 점수 높은 순, 개수 제한.
    List<Examples.Example> sim = AiPrompt.similar("중복된 행 찾기", Examples.ALL, AiPrompt.EXAMPLE_COUNT);
    if (sim.isEmpty() || sim.size() > AiPrompt.EXAMPLE_COUNT) throw new AssertionError("비슷한 예제 수: " + sim.size());
    eq(AiPrompt.similar("", Examples.ALL, 3), List.of());

    // 테이블 설명: 길면 뒤 테이블을 빼고 뺀 수를 적는다.
    AiPrompt.Column col = new AiPrompt.Column("C", "VARCHAR2(10)", true, "주석");
    String one = AiPrompt.schema(List.of(new AiPrompt.Table("T1", "표", List.of(col))));
    eq(one, "[테이블]\nT1  -- 표\n  C VARCHAR2(10) PK  -- 주석\n");
    List<AiPrompt.Column> many = new java.util.ArrayList<>();
    for (int k = 0; k < 400; k++) many.add(new AiPrompt.Column("COLUMN_" + k, "NUMBER", false, ""));
    String big = AiPrompt.schema(List.of(new AiPrompt.Table("A", "", many), new AiPrompt.Table("B", "", many)));
    if (big.length() > AiPrompt.SCHEMA_LIMIT + 100 || !big.contains("1개는 뺐습니다")) throw new AssertionError("긴 설명 줄이기: " + big.length());

    // 마지막 코드 블록.
    eq(AiPrompt.lastCode("설명\n```sql\nSELECT 1\n  FROM DUAL\n```\n끝"), "SELECT 1\n  FROM DUAL");
    eq(AiPrompt.lastCode("```java\nA\n```\n그리고\n```sql\nB\n```"), "B");
    eq(AiPrompt.lastCode("코드 없음"), null);

    // 프런트 파일이 가져오는 프로젝트 안 파일.
    eq(AiPrompt.frontImports("""
      import { ref } from 'vue'
      import Grid from '@/components/Grid.vue'
      import {
        a,
        b
      } from "../api/user"
      import './style.css'
      const X = () => import('./X.vue')
      const y = require('~/util/y')
      import Grid2 from '@/components/Grid.vue'
      """), List.of("@/components/Grid.vue", "../api/user", "./style.css", "./X.vue", "~/util/y"));
    eq(AiPrompt.frontImports("import axios from 'axios'"), List.of());

    // 엔진 기록: 탭으로 나눈 네 칸, 틀리면 null.
    AiEngine.Running r = new AiEngine.Running(54321, 1234L, "Qwen3.5-9B-Q4_K_M.gguf", "cuda");
    eq(AiEngine.parseState(AiEngine.formatState(r)), r);
    eq(AiEngine.parseState("x\t1\ta\tb"), null);
    eq(AiEngine.parseState("1\t2\t3"), null);

    // 빈 포트: 운영체제가 준 포트를 바로 열 수 있다(다른 서버와 겹치지 않음).
    int port = AiEngine.freePort();
    try (ServerSocket s = new ServerSocket(port, 1, InetAddress.getLoopbackAddress())) {
      eq(s.getLocalPort(), port);
    }
    eq(AiEngine.healthy(port), false);

    // 짝 고르기 질문: 바꿀 이름마다 빈 값을 둔 JSON 을 준다.
    if (!AiPrompt.mapQuestion("t", "SELECT 1", List.of("ORDERS", "CUST_ID"), "").contains("{\"ORDERS\": \"\", \"CUST_ID\": \"\"}"))
      throw new AssertionError("짝 고르기 빈 JSON");

    // 그림을 붙인 질문: 글 + 그림 조각 배열. 그림 없으면 글 그대로.
    String withImage = AiChat.body(List.of(AiChat.Message.user("보여?", List.of("data:image/png;base64,AA=="))), false);
    if (!withImage.contains("\"content\":[{\"type\":\"text\",\"text\":\"보여?\"},{\"type\":\"image_url\",\"image_url\":{\"url\":\"data:image/png;base64,AA==\"}}]"))
      throw new AssertionError(withImage);
    if (!AiChat.body(List.of(AiChat.Message.user("글")), true).contains("\"content\":\"글\"")) throw new AssertionError("글만");
    if (!AiChat.body(List.of(AiChat.Message.user("글")), true).contains("\"enable_thinking\":true")) throw new AssertionError("깊게 생각");

    // 그림 읽기 보조 파일 짝 · 모델 목록(보조 파일 제외) · 조각 합치기.
    java.nio.file.Path dir = java.nio.file.Files.createTempDirectory("aicheck");
    java.nio.file.Path models = java.nio.file.Files.createDirectories(dir.resolve(AiEngine.MODELS));
    java.nio.file.Path model = java.nio.file.Files.writeString(models.resolve("Qwen3.5-9B-Q4_K_M.gguf"), "m");
    java.nio.file.Files.writeString(models.resolve("mmproj-Qwen2.5-7B-F16.gguf"), "x");
    eq(AiEngine.visionFile(model), null);
    java.nio.file.Path vision = java.nio.file.Files.writeString(models.resolve("mmproj-Qwen3.5-9B-F16.gguf"), "v");
    eq(AiEngine.visionFile(model), vision);
    eq(AiEngine.models(dir), List.of(model));
    java.nio.file.Files.writeString(models.resolve("B.gguf.001"), "abc");
    java.nio.file.Files.writeString(models.resolve("B.gguf.002"), "def");
    // "abcdef" 의 SHA-256
    java.nio.file.Files.writeString(models.resolve("B.gguf.sha256"), "bef57ec7f53a6d40beb640a780a639c83bc29ac8a9816f1fc6c5c6dcd93c4721  B.gguf\n");
    java.nio.file.Files.writeString(models.resolve("C.gguf.001"), "abc");
    java.nio.file.Files.writeString(models.resolve("C.gguf.sha256"), "bef57ec7f53a6d40beb640a780a639c83bc29ac8a9816f1fc6c5c6dcd93c4721");
    try {
      ei.db.ai.app.Parts.join(models, t -> {});
      throw new AssertionError("빠진 조각을 못 알아챔");
    }
    catch (IOException e) {
      if (!e.getMessage().contains("C.gguf")) throw new AssertionError(e.getMessage());
    }
    eq(java.nio.file.Files.readString(models.resolve("B.gguf")), "abcdef");
    eq(java.nio.file.Files.exists(models.resolve("B.gguf.001")), false);
    eq(java.nio.file.Files.exists(models.resolve("C.gguf")), false);
    eq(java.nio.file.Files.exists(models.resolve("C.gguf.001")), true);
    eq(java.nio.file.Files.exists(models.resolve("C.gguf.joining")), false);
    // 옛 파일이 있어도 새 조각으로 바꾼다.
    java.nio.file.Files.delete(models.resolve("C.gguf.001"));
    java.nio.file.Files.delete(models.resolve("C.gguf.sha256"));
    java.nio.file.Files.delete(models.resolve("B.gguf.sha256"));
    java.nio.file.Files.writeString(models.resolve("B.gguf.001"), "new");
    ei.db.ai.app.Parts.join(models, t -> {});
    eq(java.nio.file.Files.readString(models.resolve("B.gguf")), "new");

    System.out.println("AiCheck 통과");
  }
}
