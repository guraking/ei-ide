package ei.db.ai;

import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 대화 하나를 JSON 파일로 남기고 다시 읽는다. */
public final class AiTalks {
  private AiTalks() {}

  /** 고친 파일 하나. sample 은 인코딩 · 줄바꿈을 따를 파일, outside 면 수정 범위 밖, applied 면 이미 소스에 넣었다. */
  public record Edit(String path, String sample, boolean fresh, boolean outside, boolean applied, String before, String after) {}

  /**
   * 코드를 쓴 답 하나. at 은 shown 에서 그 답의 차례, rest 는 어느 파일에도 넣지 못한 글, tried 면 컴파일해 봤다.
   * passed · errors · untried 는 컴파일 결과, notes 는 고친 내용, check 는 사용자가 볼 것.
   */
  public record Made(List<Edit> files, int at, String rest, boolean tried, List<String> passed, List<String> errors, List<String> untried, List<String> notes, List<String> check) {}

  /** 대화 하나. shown 은 화면에 보인 질문과 답, live 는 엔진과 주고받은 글, memo 는 shown 의 앞 memoTo 개의 요약, halted 는 코드를 쓰다 멈춘 정리, read 는 읽은 파일 → 그때 글의 해시. */
  public record Talk(List<AiChat.Message> shown, List<AiChat.Message> live, String memo, int memoTo, AiMemo.@Nullable Paper paper, String halted, Map<Path, Integer> read, @Nullable Made made) {
    String title() { return shown.isEmpty() ? "" : shown.get(0).content().strip().lines().findFirst().orElse(""); }
  }

  private static final String EXT = ".json";
  private static final int VERSION = 1;

  /** dir 에 남긴다. now 는 이 대화를 앞에서 남긴 파일(없으면 null)이고, 그 파일이 있으면 바꿔 적는다. */
  public static Path save(Path dir, LocalDate day, Talk t, @Nullable Path now) throws IOException {
    Path file = now != null && Files.isRegularFile(now) ? now : AiMd.create(dir, AiMd.name(day, t.title()), EXT, "");
    // 적다가 꺼져도 앞의 것이 남는다.
    Path part = file.resolveSibling(file.getFileName() + ".part");
    Files.writeString(part, write(t), StandardCharsets.UTF_8);
    return Files.move(part, file, StandardCopyOption.REPLACE_EXISTING);
  }

  /** dir 에 남긴 대화들, 새것부터. */
  public static List<AiMd.Saved> list(Path dir) throws IOException {
    List<AiMd.Saved> out = new ArrayList<>();
    if (!Files.isDirectory(dir)) return out;
    try (DirectoryStream<Path> all = Files.newDirectoryStream(dir, "*" + EXT)) {
      for (Path p : all) {
        String name = p.getFileName().toString();
        out.add(new AiMd.Saved(p, name.substring(0, name.length() - EXT.length()).replaceFirst("^\\d{4}-\\d\\d-\\d\\d-", ""), Files.getLastModifiedTime(p).toMillis()));
      }
    }
    out.sort(Comparator.comparingLong(AiMd.Saved::modified).reversed());
    return out;
  }

  /** 읽을 수 없는 파일이면 IOException. */
  public static Talk open(Path file) throws IOException {
    try {
      return read(Files.readString(file, StandardCharsets.UTF_8));
    }
    catch (RuntimeException e) {
      throw new IOException("대화 파일이 아니거나 깨졌습니다: " + file.getFileName(), e);
    }
  }

  static String write(Talk t) {
    Map<String, Object> m = new LinkedHashMap<>();
    m.put("version", VERSION);
    m.put("shown", messages(t.shown));
    m.put("live", messages(t.live));
    m.put("memo", t.memo);
    m.put("memoTo", t.memoTo);
    if (t.paper != null) {
      Map<String, Object> p = new LinkedHashMap<>();
      p.put("md", t.paper.md());
      p.put("file", t.paper.file() == null ? null : t.paper.file().toString());
      p.put("written", t.paper.written());
      p.put("request", t.paper.request());
      p.put("done", t.paper.done());
      m.put("paper", p);
    }
    m.put("halted", t.halted);
    Map<String, Object> read = new LinkedHashMap<>();
    t.read.forEach((k, v) -> read.put(k.toString(), v));
    m.put("read", read);
    if (t.made != null) {
      Map<String, Object> c = new LinkedHashMap<>();
      List<Object> files = new ArrayList<>();
      for (Edit e : t.made.files) {
        Map<String, Object> f = new LinkedHashMap<>();
        f.put("path", e.path);
        f.put("sample", e.sample);
        f.put("fresh", e.fresh);
        f.put("outside", e.outside);
        f.put("applied", e.applied);
        f.put("before", e.before);
        f.put("after", e.after);
        files.add(f);
      }
      c.put("files", files);
      c.put("at", t.made.at);
      c.put("rest", t.made.rest);
      c.put("tried", t.made.tried);
      c.put("passed", t.made.passed);
      c.put("errors", t.made.errors);
      c.put("untried", t.made.untried);
      c.put("notes", t.made.notes);
      c.put("check", t.made.check);
      m.put("made", c);
    }
    return Json.write(m);
  }

  static Talk read(String text) {
    Object m = Json.parse(text);
    Map<Path, Integer> read = new LinkedHashMap<>();
    if (Json.at(m, "read") instanceof Map<?, ?> all) {
      for (Map.Entry<?, ?> e : all.entrySet()) {
        Path p = path((String)e.getKey());
        if (p != null) read.put(p, ((Double)e.getValue()).intValue());
      }
    }
    Object p = Json.at(m, "paper");
    Object c = Json.at(m, "made");
    List<Edit> files = new ArrayList<>();
    if (c != null) {
      for (Object f : (List<?>)Json.at(c, "files")) {
        files.add(new Edit(string(f, "path"), string(f, "sample"), yes(f, "fresh"), yes(f, "outside"), yes(f, "applied"), string(f, "before"), string(f, "after")));
      }
    }
    return new Talk(messages(Json.at(m, "shown")), messages(Json.at(m, "live")), string(m, "memo"), number(m, "memoTo"),
                    p == null ? null : new AiMemo.Paper(string(p, "md"), path(Json.string(p, "file")), string(p, "written"), string(p, "request"), yes(p, "done")),
                    string(m, "halted"), read,
                    c == null ? null : new Made(files, number(c, "at"), string(c, "rest"), yes(c, "tried"), strings(c, "passed"), strings(c, "errors"), strings(c, "untried"), strings(c, "notes"), strings(c, "check")));
  }

  /** 그림은 남기지 않고, 있었다는 것만 글로 적는다. */
  private static List<Object> messages(List<AiChat.Message> all) {
    List<Object> out = new ArrayList<>();
    for (AiChat.Message a : all) {
      Map<String, Object> m = new LinkedHashMap<>();
      m.put("role", a.role());
      m.put("content", a.images().isEmpty() ? a.content() : a.content() + "\n(같이 보낸 그림 " + a.images().size() + "장은 대화를 닫으면서 없어져 이제 볼 수 없다.)");
      if (!a.thought().isEmpty()) m.put("thought", a.thought());
      if (a.more()) m.put("more", true);
      if (!a.calls().isEmpty()) {
        List<Object> calls = new ArrayList<>();
        for (AiChat.Call c : a.calls()) calls.add(call(c));
        m.put("calls", calls);
      }
      if (a.of() != null) m.put("of", call(a.of()));
      out.add(m);
    }
    return out;
  }

  private static List<AiChat.Message> messages(Object all) {
    List<AiChat.Message> out = new ArrayList<>();
    for (Object m : (List<?>)all) {
      List<AiChat.Call> calls = new ArrayList<>();
      if (Json.at(m, "calls") instanceof List<?> l) for (Object c : l) calls.add(called(c));
      Object of = Json.at(m, "of");
      String thought = Json.string(m, "thought");
      out.add(new AiChat.Message(string(m, "role"), string(m, "content"), List.of(), thought == null ? "" : thought, yes(m, "more"), List.copyOf(calls), of == null ? null : called(of)));
    }
    return out;
  }

  /** args 가 null 이면 읽지 못한 호출이다. */
  private static Map<String, Object> call(AiChat.Call c) {
    Map<String, Object> m = new LinkedHashMap<>();
    m.put("id", c.id());
    m.put("name", c.name());
    m.put("json", c.json());
    m.put("args", c.args());
    return m;
  }

  private static AiChat.Call called(Object m) { return new AiChat.Call(string(m, "id"), string(m, "name"), (Map<?, ?>)Json.at(m, "args"), string(m, "json")); }

  private static String string(Object m, String key) {
    String v = Json.string(m, key);
    if (v == null) throw new IllegalArgumentException(key);
    return v;
  }

  private static boolean yes(Object m, String key) { return Boolean.TRUE.equals(Json.at(m, key)); }

  private static int number(Object m, String key) { return ((Double)Json.at(m, key)).intValue(); }

  private static List<String> strings(Object m, String key) {
    List<String> out = new ArrayList<>();
    for (Object v : (List<?>)Json.at(m, key)) out.add((String)v);
    return out;
  }

  private static @Nullable Path path(@Nullable String text) {
    if (text == null) return null;
    try {
      return Path.of(text);
    }
    catch (InvalidPathException e) {
      AiCuts.note("지난 대화", "이 PC 에서 쓸 수 없는 경로라 뺌: " + text);
      return null;
    }
  }
}
