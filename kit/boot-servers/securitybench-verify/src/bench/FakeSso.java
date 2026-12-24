package bench;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import com.unboundid.ldap.listener.InMemoryDirectoryServer;
import com.unboundid.ldap.listener.InMemoryDirectoryServerConfig;
import com.unboundid.ldap.listener.InMemoryListenerConfig;
import com.unboundid.ldap.listener.interceptor.InMemoryInterceptedSimpleBindRequest;
import com.unboundid.ldap.listener.interceptor.InMemoryOperationInterceptor;
import com.unboundid.ldap.sdk.SimpleBindRequest;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;

/**
 * 설정의 https://sso.example.com(OAuth2) · ldap://ldap.example.com(LDAP · AD) 대신 쓰는 가짜 서버.
 * OAuth2: 인가 코드가 곧 사용자 아이디다. LDAP: 사용자 kim · lee(비밀번호 1234), 그룹 PURCHASE 에 kim.
 */
final class FakeSso {

    private static final String WEB = "https://sso.example.com";
    private static final String LDAP = "ldap://ldap.example.com";
    private static HttpServer web;
    private static InMemoryDirectoryServer ldap;

    private FakeSso() {
    }

    static String replace(String setting) {
        try {
            if (setting.contains(WEB)) {
                return setting.replace(WEB, "http://localhost:" + web().getAddress().getPort());
            }
            return setting.contains(LDAP) ? setting.replace(LDAP, "ldap://localhost:" + ldap().getListenPort()) : setting;
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static HttpServer web() throws IOException {
        if (web == null) {
            web = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
            web.createContext("/token", x -> {
                String form = new String(x.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                String code = form.replaceFirst("(?s).*code=(\\w+).*", "$1");
                json(x, "{\"access_token\":\"" + code + "\",\"token_type\":\"Bearer\",\"expires_in\":300}");
            });
            web.createContext("/userinfo", x -> json(x, "{\"sub\":\"" + x.getRequestHeaders().getFirst("Authorization").replace("Bearer ", "")
                    + "\",\"email\":\"user@example.com\"}"));
            web.start();
        }
        return web;
    }

    private static void json(HttpExchange x, String body) throws IOException {
        byte[] b = body.getBytes(StandardCharsets.UTF_8);
        x.getResponseHeaders().set("Content-Type", "application/json");
        x.sendResponseHeaders(200, b.length);
        x.getResponseBody().write(b);
        x.close();
    }

    private static InMemoryDirectoryServer ldap() throws Exception {
        if (ldap == null) {
            InMemoryDirectoryServerConfig c = new InMemoryDirectoryServerConfig("dc=corp,dc=example,dc=com");
            c.setSchema(null);
            c.setListenerConfigs(InMemoryListenerConfig.createLDAPConfig("ldap", 0));
            c.addAdditionalBindCredentials("cn=reader,dc=corp,dc=example,dc=com", "reader-secret");
            // AD 는 DN 대신 kim@corp.example.com 으로 bind 한다
            c.addInMemoryOperationInterceptor(new InMemoryOperationInterceptor() {
                @Override
                public void processSimpleBindRequest(InMemoryInterceptedSimpleBindRequest r) {
                    String dn = r.getRequest().getBindDN();
                    if (dn.endsWith("@corp.example.com")) {
                        r.setRequest(new SimpleBindRequest("uid=" + dn.substring(0, dn.indexOf('@')) + ",ou=people,dc=corp,dc=example,dc=com",
                                r.getRequest().getPassword().stringValue()));
                    }
                }
            });
            ldap = new InMemoryDirectoryServer(c);
            ldap.add("dn: dc=corp,dc=example,dc=com", "objectClass: domain", "dc: corp");
            ldap.add("dn: ou=people,dc=corp,dc=example,dc=com", "objectClass: organizationalUnit", "ou: people");
            ldap.add("dn: ou=groups,dc=corp,dc=example,dc=com", "objectClass: organizationalUnit", "ou: groups");
            String[] ids = {"kim", "lee"};
            for (String id : ids) {
                ldap.add("dn: uid=" + id + ",ou=people,dc=corp,dc=example,dc=com", "objectClass: user", "uid: " + id, "cn: " + id,
                        "userPrincipalName: " + id + "@corp.example.com", "userPassword: 1234",
                        "memberOf: CN=" + ("kim".equals(id) ? "PURCHASE" : "QUALITY") + ",OU=groups,DC=corp,DC=example,DC=com");
            }
            ldap.add("dn: cn=PURCHASE,ou=groups,dc=corp,dc=example,dc=com", "objectClass: groupOfNames", "cn: PURCHASE",
                    "member: uid=kim,ou=people,dc=corp,dc=example,dc=com");
            ldap.startListening();
        }
        return ldap;
    }
}
