package bench;

import java.net.http.HttpResponse;

/** 응답 하나와 보낸 요청(「GET /api/parts」). */
public final class Res {
    public final String request;
    public final int status;
    public final String body;
    private final HttpResponse<String> raw;

    Res(String request, HttpResponse<String> raw) {
        this.request = request;
        this.raw = raw;
        this.status = raw.statusCode();
        this.body = raw.body();
    }

    /** 헤더 값. 여러 개면 「, 」 로 잇고, 없으면 null. */
    public String header(String name) {
        java.util.List<String> all = raw.headers().allValues(name);
        return all.isEmpty() ? null : String.join(", ", all);
    }

    /** 리다이렉트 주소에서 http://localhost:포트 를 뗀 것. */
    public String location() {
        String l = header("Location");
        return l == null ? null : l.replaceFirst("^https?://localhost:\\d+", "");
    }

    /** JSON 바디의 필드 값(글). */
    public String json(String field) {
        try {
            com.fasterxml.jackson.databind.JsonNode n = new com.fasterxml.jackson.databind.ObjectMapper().readTree(body).path(field);
            return n.isMissingNode() ? null : n.asText();
        } catch (java.io.IOException e) {
            return null;
        }
    }

    @Override
    public String toString() {
        return status + (location() == null ? "" : " → " + location()) + (body.isEmpty() ? "" : " " + body);
    }
}
