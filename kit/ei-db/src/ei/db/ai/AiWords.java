package ei.db.ai;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 질문의 업무 말이 소스에 어떤 이름으로 있는지 찾는다. 프로젝트마다 다르므로 다국어 파일의 키, 테이블 · 칼럼 설명에서 읽고,
 * 그래도 없으면 소스에 실제로 있는 영문 낱말들을 보여 주고 AI 에게 묻는다. IntelliJ 클래스를 쓰지 않는다.
 */
public final class AiWords {
  private AiWords() {}

  /** 업무 말 하나에 붙이는 이름 수. */
  static final int NAMES = 6;
  /** AI 에게 보이는 소스의 영문 낱말 수. */
  private static final int VOCABULARY = 500;
  /** 화면에 보이는 짧은 글만 본다(글자). */
  private static final int VALUE = 60;
  private static final int KEYS = 400;

  // shortcut: 색인하는 크기(AiSource.MAX_FILE_BYTES)보다 큰 다국어 파일은 보지 않는다. 그런 프로젝트가 나오면 따로 읽는다.
  private static final Pattern LANGUAGE = Pattern.compile("(?i)(?:^|/)(?:[^/]*(?:locale|i18n|lang|message|translation|label)[^/]*/)(?:.*/)?[^/]*\\.(?:json|js|ts|properties)$|(?:^|/)[^/]*(?:message|label|i18n|lang)[^/]*\\.(?:json|properties)$|(?:^|/)ko(?:[-_]kr)?\\.(?:json|js|ts)$");
  private static final Pattern ENTRY = Pattern.compile("([\"']?)([\\w$.-]+)\\1\\s*:\\s*(?:(\\{)|\"((?:[^\"\\\\]|\\\\.)*)\"|'((?:[^'\\\\]|\\\\.)*)')|([{}])");
  private static final Pattern PROPERTY = Pattern.compile("(?m)^\\s*([\\w.$-]+)\\s*[=:]\\s*(.+)$");
  private static final Pattern ESCAPED = Pattern.compile("\\\\u([0-9a-fA-F]{4})");
  private static final Pattern HANGUL = Pattern.compile("[가-힣]");
  private static final Pattern NOTED = Pattern.compile("(?i)COMMENT\\s+ON\\s+(?:TABLE|COLUMN)\\s+[\"`]?([\\w.$\"`]+?)[\"`]?\\s+IS\\s+'([^']*[가-힣][^']*)'|(?m)^\\s*[`\"]?(\\w+)[`\"]?\\s+\\w+[^\\n]*?\\bCOMMENT\\s+'([^']*[가-힣][^']*)'|CREATE\\s+TABLE\\s+(?:IF\\s+NOT\\s+EXISTS\\s+)?[`\"]?([\\w.]+)[`\"]?[^;]*?\\)[^;)]*COMMENT\\s*=?\\s*'([^']*[가-힣][^']*)'");

  /** 다국어 파일의 키(점으로 이은 것) → 한국어 글. */
  static Map<String, String> spoken(AiSource source) {
    Map<String, String> out = new LinkedHashMap<>();
    for (Path p : source.files(LANGUAGE)) {
      String text;
      try {
        text = AiSource.read(p);
      }
      catch (IOException e) {
        // 지금 읽을 수 없는 파일은 넘어간다.
        AiCuts.note("건너뜀", "낱말을 찾다 읽지 못한 파일: " + p);
        continue;
      }
      if (p.toString().endsWith(".properties")) {
        Matcher m = PROPERTY.matcher(text);
        while (m.find()) keep(out, m.group(1), ESCAPED.matcher(m.group(2)).replaceAll(r -> Matcher.quoteReplacement(String.valueOf((char)Integer.parseInt(r.group(1), 16)))));
        continue;
      }
      Deque<String> in = new ArrayDeque<>();
      Matcher m = ENTRY.matcher(text);
      while (m.find()) {
        if ("}".equals(m.group(6))) {
          if (!in.isEmpty()) in.removeLast();
        }
        else if (m.group(6) != null) in.addLast("");
        else if (m.group(3) != null) in.addLast(m.group(2));
        else {
          StringBuilder key = new StringBuilder();
          for (String one : in) if (!one.isEmpty()) key.append(one).append('.');
          keep(out, key + m.group(2), m.group(4) != null ? m.group(4) : m.group(5));
        }
      }
    }
    return out;
  }

  private static void keep(Map<String, String> out, String key, String value) {
    String v = value.strip();
    if (v.length() <= VALUE && HANGUL.matcher(v).find()) out.putIfAbsent(key, v);
  }

  /** 글에 want 가 든 키를 쓰는 파일 → 그 글들. */
  static Map<Path, Set<String>> used(AiSource source, List<Pattern> want, Map<String, String> spoken) {
    Map<Path, Set<String>> out = new HashMap<>();
    int n = 0;
    List<String> past = new ArrayList<>();
    Map<Path, String> texts = new HashMap<>();
    for (Map.Entry<String, String> e : spoken.entrySet()) {
      if (want.stream().noneMatch(w -> w.matcher(e.getValue()).find())) continue;
      if (n++ >= KEYS) {
        past.add(e.getKey());
        continue;
      }
      String key = e.getKey();
      // js · ts 의 언어 파일은 ko.order.title 처럼 언어 이름부터 적기도 한다.
      String bare = key.replaceFirst("^(?:ko|kr|ko[-_]KR|messages?|default)\\.", "");
      Pattern written = Pattern.compile("[\"'`](?:\\w+:)?(?:" + Pattern.quote(key) + "|" + Pattern.quote(bare) + ")[\"'`]");
      for (Map.Entry<Path, Double> f : source.holding(bare.substring(bare.lastIndexOf('.') + 1)).entrySet()) {
        if (f.getValue() < 1 || LANGUAGE.matcher(source.relative(f.getKey())).find()) continue;
        String text = texts.computeIfAbsent(f.getKey(), p -> {
          try {
            return AiSource.read(p);
          }
          catch (IOException ex) {
            return "";
          }
        });
        if (written.matcher(text).find()) out.computeIfAbsent(f.getKey(), k -> new LinkedHashSet<>()).add(e.getValue());
      }
    }
    AiCuts.left("글이 맞은 다국어 키 " + KEYS + "개", past);
    return out;
  }

  /** 테이블 · 칼럼 이름 → 설명(sql 파일의 COMMENT). */
  static Map<String, String> noted(AiSource source) {
    Map<String, String> out = new LinkedHashMap<>();
    for (Path p : source.files(Pattern.compile("(?i)\\.sql$"))) {
      try {
        Matcher m = NOTED.matcher(AiSource.read(p));
        while (m.find()) {
          int k = m.group(1) != null ? 1 : m.group(3) != null ? 3 : 5;
          String name = m.group(k).replaceAll("[\"`]", "");
          out.putIfAbsent(name.substring(name.lastIndexOf('.') + 1), m.group(k + 1));
        }
      }
      catch (IOException e) {
        // 지금 읽을 수 없는 파일은 넘어간다.
        AiCuts.note("건너뜀", "낱말 설명을 찾다 읽지 못한 파일: " + p);
      }
    }
    return out;
  }

  /** 소스에서 찾지 못한 말들이 어떤 이름일지 묻는 글. */
  public static String ask(AiSource source, String question, List<String> strange) {
    return "아래 [요청] 의 업무 말이 소스에 그대로는 없다. 이 프로젝트는 영문 이름을 쓴다. 말마다 소스에서 쓸 만한 이름을 고른다. 답을 쓰지 말고 이름만 적는다.\n\n[요청]\n" + question.strip()
           + "\n\n[찾지 못한 말]\n" + String.join(", ", strange) + "\n\n[이 프로젝트의 파일 이름을 이루는 낱말]\n" + String.join(" ", source.vocabulary(VOCABULARY))
           + "\n\n[답하는 꼴] 말마다 한 줄. 위 낱말에 있는 것을 먼저, 없으면 흔한 영문 이름이나 줄임말. 많아야 " + NAMES + "개.\n부품: part, item\n";
  }

  private static final Pattern LINE = Pattern.compile("(?m)^[\\s>*`#-]*([가-힣A-Za-z0-9 ]+?)[*`]*\\s*[:：]\\s*(.+)$");
  private static final Pattern NAME = Pattern.compile("[A-Za-z][A-Za-z0-9_]{1,40}");

  /** 답이 적은 이름들. strange 에 없는 말은 넘긴다. */
  public static Map<String, List<String>> parse(String answer, List<String> strange) {
    Map<String, List<String>> out = new LinkedHashMap<>();
    Matcher m = LINE.matcher(answer.replaceAll("(?s)<think>.*?(?:</think>|$)", ""));
    while (m.find()) {
      String word = m.group(1).strip();
      if (!strange.contains(word)) continue;
      List<String> names = new ArrayList<>();
      Matcher n = NAME.matcher(m.group(2));
      while (n.find()) if (!names.contains(n.group().toLowerCase(Locale.ROOT))) names.add(n.group().toLowerCase(Locale.ROOT));
      names = AiCuts.first(names, NAMES, "「" + word + "」 의 영문 이름");
      if (!names.isEmpty()) out.put(word, names);
    }
    return out;
  }
}
