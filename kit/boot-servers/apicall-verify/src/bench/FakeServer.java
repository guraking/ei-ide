package bench;

import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import com.sun.net.httpserver.HttpsConfigurator;
import com.sun.net.httpserver.HttpsServer;

import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;

/**
 * 가짜 상대 서버(http 는 port, 스스로 서명한 인증서의 https 는 port + 1).
 * 「--- 서버」 줄: 「메서드 주소 | 상태 | 바디 || 옵션; 옵션」. 옵션은 「지연=밀리초」 또는 「헤더이름=값」.
 * 상태 자리에 「끊김」 을 쓰면 응답 없이 연결을 끊는다. 같은 주소를 여러 줄 쓰면 위에서부터 한 번씩 쓰고 마지막 줄은 계속 쓴다.
 * 주소는 쿼리스트링까지 같은 줄을 먼저 찾고, 없으면 쿼리스트링을 뺀 경로로 찾는다.
 */
public final class FakeServer {

    public static final String DROP = "끊김";

    /** 받은 요청. uri 는 받은 그대로(인코딩된 채)다. */
    public record Req(String method, String uri, Headers headers, byte[] bytes) {
        public String body() {
            return new String(bytes, StandardCharsets.UTF_8);
        }

        public String header(String name) {
            return headers.getFirst(name);
        }

        @Override
        public String toString() {
            return method + " " + uri;
        }
    }

    /** status 0 은 응답 없이 끊기. */
    public record Res(int status, byte[] bytes, Map<String, String> headers, long delayMs) {
        public static Res of(int status, String body) {
            return new Res(status, body.getBytes(StandardCharsets.UTF_8), Map.of("Content-Type", "application/json"), 0);
        }
    }

    public interface Handler {
        Res handle(Req req) throws Exception;
    }

    private final HttpServer http;
    private final HttpsServer https;
    private final Map<String, Deque<Handler>> handlers = new ConcurrentHashMap<>();
    private final List<Req> requests = Collections.synchronizedList(new ArrayList<>());
    private final List<String> unknown = Collections.synchronizedList(new ArrayList<>());

    FakeServer(int port, Path keyStore, String password) throws Exception {
        http = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), port), 0);
        KeyStore ks = KeyStore.getInstance("PKCS12");
        try (InputStream in = Files.newInputStream(keyStore)) {
            ks.load(in, password.toCharArray());
        }
        KeyManagerFactory kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        kmf.init(ks, password.toCharArray());
        SSLContext ssl = SSLContext.getInstance("TLS");
        ssl.init(kmf.getKeyManagers(), null, null);
        https = HttpsServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), port + 1), 0);
        https.setHttpsConfigurator(new HttpsConfigurator(ssl));
        for (HttpServer s : List.of(http, https)) {
            s.createContext("/", this::serve);
            s.setExecutor(Executors.newCachedThreadPool(r -> {
                Thread t = new Thread(r, "fake-server");
                t.setDaemon(true);
                return t;
            }));
            s.start();
        }
    }

    /** 앞 예제의 응답 · 기록을 지우고 이 예제의 「--- 서버」 줄을 넣는다. */
    void reset(String script) {
        handlers.clear();
        requests.clear();
        unknown.clear();
        for (String line : script.split("\n")) {
            if (line.isBlank()) {
                continue;
            }
            String[] cells = line.split(" \\| ?", 3);
            if (cells.length < 2) {
                throw new IllegalArgumentException("서버 줄은 「메서드 주소 | 상태 | 바디」 입니다: " + line);
            }
            String rest = cells.length == 3 ? cells[2] : "";
            int split = rest.lastIndexOf("||");
            String options = split < 0 ? "" : rest.substring(split + 2);
            String body = (split < 0 ? rest : rest.substring(0, split)).strip();
            Map<String, String> headers = new java.util.LinkedHashMap<>();
            if (!body.isEmpty()) {
                headers.put("Content-Type", "application/json");
            }
            long delay = 0;
            for (String option : options.split(";")) {
                int eq = option.indexOf('=');
                if (eq < 0) {
                    continue;
                }
                String name = option.substring(0, eq).strip();
                String value = option.substring(eq + 1).strip();
                if (name.equals("지연")) {
                    delay = Long.parseLong(value);
                } else {
                    headers.put(name, value);
                }
            }
            String status = cells[1].strip();
            Res res = new Res(status.equals(DROP) ? 0 : Integer.parseInt(status), body.getBytes(StandardCharsets.UTF_8), headers, delay);
            on(cells[0].strip(), req -> res);
        }
    }

    /** 「메서드 주소」 에 응답을 더한다. 같은 주소에 여러 번 더하면 한 번씩 차례로 쓰고 마지막은 계속 쓴다. */
    public void on(String key, Handler handler) {
        handlers.computeIfAbsent(key, k -> new ArrayDeque<>()).add(handler);
    }

    /** 지금까지 받은 요청(받은 순서). */
    public List<Req> requests() {
        synchronized (requests) {
            return new ArrayList<>(requests);
        }
    }

    /** 마지막으로 받은 요청. 없으면 IllegalStateException. */
    public Req last() {
        List<Req> all = requests();
        if (all.isEmpty()) {
            throw new IllegalStateException("상대 서버가 받은 요청이 없습니다.");
        }
        return all.get(all.size() - 1);
    }

    /** 「메서드 경로」 로 시작하는 요청 수. */
    public int count(String prefix) {
        int n = 0;
        for (Req r : requests()) {
            if (r.toString().startsWith(prefix)) {
                n++;
            }
        }
        return n;
    }

    List<String> unknown() {
        return new ArrayList<>(unknown);
    }

    private void serve(HttpExchange x) throws IOException {
        URI uri = x.getRequestURI();
        String raw = uri.getRawPath() + (uri.getRawQuery() == null ? "" : "?" + uri.getRawQuery());
        Headers headers = new Headers();
        headers.putAll(x.getRequestHeaders());
        Req req = new Req(x.getRequestMethod(), raw, headers, x.getRequestBody().readAllBytes());
        requests.add(req);
        Handler handler = next(req.method() + " " + raw);
        if (handler == null) {
            handler = next(req.method() + " " + uri.getRawPath());
        }
        try {
            if (handler == null) {
                unknown.add(req.toString());
                handler = r -> Res.of(599, "가짜 서버에 없는 요청: " + r);
            }
            Res res = handler.handle(req);
            if (res.delayMs() > 0) {
                Thread.sleep(res.delayMs());
            }
            if (res.status() == 0) {
                x.close();
                return;
            }
            for (Map.Entry<String, String> h : res.headers().entrySet()) {
                // 헤더 글은 바이트 그대로 나가므로 한글 파일 이름도 넣을 수 있게 UTF-8 바이트로 담는다
                x.getResponseHeaders().add(h.getKey(), new String(h.getValue().getBytes(StandardCharsets.UTF_8), StandardCharsets.ISO_8859_1));
            }
            boolean empty = res.bytes().length == 0 || req.method().equals("HEAD");
            x.sendResponseHeaders(res.status(), empty ? -1 : res.bytes().length);
            if (!empty) {
                x.getResponseBody().write(res.bytes());
            }
        } catch (IOException gone) {
            // 타임아웃으로 먼저 끊은 클라이언트
        } catch (Exception e) {
            unknown.add(req + " 처리 중 " + e);
        } finally {
            x.close();
        }
    }

    private Handler next(String key) {
        Deque<Handler> q = handlers.get(key);
        if (q == null) {
            return null;
        }
        synchronized (q) {
            return q.size() > 1 ? q.poll() : q.peek();
        }
    }
}
