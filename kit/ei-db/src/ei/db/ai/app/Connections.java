package ei.db.ai.app;

import ei.db.DbConfig;
import ei.db.DbKind;
import ei.db.Drivers;
import ei.db.ai.AiEngine;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.Driver;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;

/**
 * 도우미 프로그램의 DB 접속 목록(~/.moa-ai/connections.properties)과 드라이버 읽기. 비밀번호는 저장하지 않는다(켤 때마다 묻는다).
 * 드라이버는 도우미 폴더의 drivers 아래 jar, 없으면 ~/.m2(Moa 가 받아 둔 것)에서 찾는다.
 */
final class Connections {
  private Connections() {}

  private static final String FILE = "connections.properties";
  private static final String DRIVERS = "drivers";
  private static final Map<DbKind, Driver> LOADED = new ConcurrentHashMap<>();

  static List<DbConfig> load() throws IOException {
    List<DbConfig> out = new ArrayList<>();
    Path f = AiEngine.stateDir().resolve(FILE);
    if (!Files.isRegularFile(f)) return out;
    Properties p = new Properties();
    try (Reader r = Files.newBufferedReader(f, StandardCharsets.UTF_8)) {
      p.load(r);
    }
    for (int k = 0; p.containsKey(k + ".name"); k++) {
      DbConfig c = new DbConfig();
      c.name = p.getProperty(k + ".name");
      try {
        c.kind = DbKind.valueOf(p.getProperty(k + ".kind", DbKind.ORACLE.name()));
        c.port = Integer.parseInt(p.getProperty(k + ".port", String.valueOf(c.kind.defaultPort)));
      }
      catch (IllegalArgumentException e) {
        continue; // 손으로 고쳐 틀린 줄은 건너뛴다(다음 저장 때 빠진다).
      }
      c.host = p.getProperty(k + ".host", "");
      c.service = p.getProperty(k + ".service", "");
      c.sid = Boolean.parseBoolean(p.getProperty(k + ".sid", "false"));
      c.user = p.getProperty(k + ".user", "");
      c.schema = p.getProperty(k + ".schema", "");
      c.readOnly = true;
      out.add(c);
    }
    return out;
  }

  static void save(List<DbConfig> list) throws IOException {
    Properties p = new Properties();
    for (int k = 0; k < list.size(); k++) {
      DbConfig c = list.get(k);
      p.setProperty(k + ".name", c.name);
      p.setProperty(k + ".kind", c.kind.name());
      p.setProperty(k + ".host", c.host);
      p.setProperty(k + ".port", String.valueOf(c.port));
      p.setProperty(k + ".service", c.service);
      p.setProperty(k + ".sid", String.valueOf(c.sid));
      p.setProperty(k + ".user", c.user);
      p.setProperty(k + ".schema", c.schema == null ? "" : c.schema);
    }
    Files.createDirectories(AiEngine.stateDir());
    try (Writer w = Files.newBufferedWriter(AiEngine.stateDir().resolve(FILE), StandardCharsets.UTF_8)) {
      p.store(w, "Moa AI 도우미 접속 목록(비밀번호 없음)");
    }
  }

  /** 읽기 전용 접속(실행 칸은 따로 SqlGuard 로 쓰기 문장을 막는다). 드라이버가 없거나 접속이 안 되면 SQLException(까닭 글). */
  static Connection open(Path home, DbConfig c, String password) throws SQLException {
    Driver d = driver(home, c.kind);
    Properties p = new Properties();
    p.setProperty("user", c.user);
    p.setProperty("password", password);
    if (c.kind == DbKind.ORACLE) p.setProperty("remarksReporting", "true");
    // PostgreSQL 드라이버는 자동 커밋에서 읽기 전용을 무시한다. always 면 세션 전체를 읽기 전용으로 둔다.
    if (c.kind == DbKind.POSTGRES) p.setProperty("readOnlyMode", "always");
    Connection conn = d.connect(c.url(), p);
    if (conn == null) throw new SQLException("드라이버가 이 주소를 받지 않았습니다: " + c.url());
    conn.setReadOnly(true);
    return conn;
  }

  private static Driver driver(Path home, DbKind kind) throws SQLException {
    Driver d = LOADED.get(kind);
    if (d != null) return d;
    Path jar = driverJar(home, kind);
    if (jar == null) {
      throw new SQLException(kind.label + " 드라이버 jar 가 없습니다. 도우미 폴더의 drivers 에 " + kind.downloadArtifact +
                             " jar 를 넣거나, Moa 에서 이 DB 에 한 번 접속해 받아 두세요.");
    }
    try {
      URL url = jar.toUri().toURL();
      d = (Driver)new URLClassLoader(new URL[]{url}, Connections.class.getClassLoader()).loadClass(kind.driverClass)
        .getDeclaredConstructor().newInstance();
    }
    catch (ReflectiveOperationException | IOException | ClassCastException e) {
      throw new SQLException("드라이버를 읽지 못했습니다(" + jar + "): " + e.getMessage(), e);
    }
    LOADED.put(kind, d);
    return d;
  }

  private static Path driverJar(Path home, DbKind kind) {
    Path dir = home.resolve(DRIVERS);
    if (Files.isDirectory(dir)) {
      try (Stream<Path> files = Files.list(dir)) {
        for (Path p : (Iterable<Path>)files::iterator) {
          String n = p.getFileName().toString().toLowerCase(Locale.ROOT);
          if (n.startsWith(kind.artifactPrefix) && n.endsWith(".jar")) return p;
        }
      }
      catch (IOException e) {
        // drivers 폴더를 못 읽으면 ~/.m2 에서 찾는다.
      }
    }
    return Drivers.findInMaven(kind);
  }
}
