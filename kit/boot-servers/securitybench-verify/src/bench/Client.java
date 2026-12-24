package bench;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;

/** 브라우저 하나. 쿠키(세션)를 기억하고 리다이렉트는 따라가지 않는다. header() 로 넣은 헤더는 다음 요청 한 번에만 붙는다. */
public final class Client {
    private static final HttpClient HTTP = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build();
    private final int port;
    private final Map<String, String> next = new LinkedHashMap<>();
    /** 쿠키 이름 → 값. 확인 코드가 바꿔도 된다. */
    public final Map<String, String> cookies = new LinkedHashMap<>();

    Client(int port) {
        this.port = port;
    }

    public Client header(String name, String value) {
        next.put(name, value);
        return this;
    }

    public Client bearer(String token) {
        return header("Authorization", "Bearer " + token);
    }

    public Client basic(String id, String password) {
        return header("Authorization", "Basic " + Base64.getEncoder().encodeToString((id + ":" + password).getBytes(StandardCharsets.UTF_8)));
    }

    /** 로그인된 상태로 보낸다(예제의 UserDetailsService, 없으면 kim · lee = USER, admin = ADMIN). */
    public Client user(String id) {
        return header(Harness.USER, id);
    }

    /** 세션에 있는 CSRF 토큰을 X-CSRF-TOKEN 으로 같이 보낸다. */
    public Client csrf() {
        byte[] t = Harness.CSRF_VALUE.getBytes(StandardCharsets.UTF_8);
        byte[] masked = new byte[t.length * 2];
        System.arraycopy(t, 0, masked, t.length, t.length);
        boolean xor = org.springframework.boot.SpringBootVersion.getVersion().startsWith("3");
        header(Harness.CSRF, "y");
        return header("X-CSRF-TOKEN", xor ? Base64.getUrlEncoder().encodeToString(masked) : Harness.CSRF_VALUE);
    }

    public Res get(String url) {
        return send("GET", url, null);
    }

    public Res post(String url, String body) {
        return send("POST", url, body);
    }

    /** body 가 { [ 로 시작하면 JSON, 아니면 폼(a=1&amp;b=2). */
    public Res send(String method, String url, String body) {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create("http://localhost:" + port + url))
                .method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body));
        if (body != null) {
            b.header("Content-Type", body.startsWith("{") || body.startsWith("[") ? "application/json" : "application/x-www-form-urlencoded");
        }
        next.forEach(b::header);
        next.clear();
        if (!cookies.isEmpty()) {
            StringBuilder c = new StringBuilder();
            cookies.forEach((k, v) -> c.append(c.length() == 0 ? "" : "; ").append(k).append('=').append(v));
            b.header("Cookie", c.toString());
        }
        HttpResponse<String> r;
        try {
            r = HTTP.send(b.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (IOException | InterruptedException e) {
            throw new IllegalStateException(e);
        }
        for (String set : r.headers().allValues("Set-Cookie")) {
            String pair = set.split(";", 2)[0];
            String name = pair.substring(0, pair.indexOf('='));
            String value = pair.substring(name.length() + 1);
            if (value.isEmpty() || set.toLowerCase().contains("max-age=0")) {
                cookies.remove(name);
            } else {
                cookies.put(name, value);
            }
        }
        return new Res(method + " " + url, r);
    }
}
