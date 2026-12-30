package ei.db.ai;

import ei.db.front.FrontFlow;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 소스 폴더 색인: 질문의 낱말(클래스 · 테이블 · 화면 이름, 한글 낱말)과 가장 관련 있는 파일 조각을 찾아 AI 에게 같이 보낸다.
 * 색인은 이 PC 의 메모리에만 두고 밖으로 보내지 않는다. 다시 읽을 때(refresh)는 크기 · 고친 시각이 바뀐 파일만 다시 읽는다.
 * 낱말: 영문 이름은 통째(소문자)와 카멜 · 밑줄 조각, 밑줄을 뺀 붙임 꼴(SUP_PART_LINK 와 SupPartLink 가 만나게), 한글은 두 글자 조각.
 * 파일 점수는 BM25, 질문에 파일 이름(확장자 뺀 것)이 그대로 있으면 크게 올린다. 고른 파일에서는 질문 낱말이 가장 많이 모인 줄 묶음을 보낸다.
 * 질문과 관련이 뚜렷한 파일만 보낸다: 질문에 소스에 있는 영문 이름이 있으면 그 이름이 든 파일만, 한글뿐이면 한글 낱말이 대부분 든 파일만,
 * 그중 맨 앞 파일보다 점수가 많이 낮은 것은 뺀다. 「이 코드 설명해줘」처럼 찾을 낱말이 없는 질문이면 아무것도 보내지 않는다.
 */
public final class AiSource {
  public static final Set<String> EXTS = Set.of("java", "kt", "xml", "vue", "js", "ts", "jsx", "tsx", "mjs", "cjs", "sql", "jsp",
                                                 "jspf", "jspx", "tag", "tagx", "html", "htm", "properties", "yml", "yaml", "json");
  static final Set<String> SKIP_DIRS = Set.of("node_modules", ".git", ".svn", ".idea", ".vscode", ".gradle", ".moa-ai", "target", "build",
                                              "dist", "out", "bin", "coverage", ".nuxt", ".next", "logs", "generated");
  /** 이보다 큰 파일은 묶은 js · 만든 파일로 보고 색인하지 않는다. */
  public static final long MAX_FILE_BYTES = 512L * 1024;
  /** 색인할 파일 수 한도(메모리). 넘으면 그 뒤 파일은 건너뛰고 알린다. */
  static final int MAX_FILES = 80_000;
  private static final long LARGE_BYTES = 8L * 1024 * 1024;
  private static final Set<String> NAMED = Set.of("java", "xml", "sql");
  /** 보낼 파일 수, 한 파일에서 보내는 줄 묶음 크기와 이동 폭(줄). */
  static final int TOP_FILES = 6;
  static final int WINDOW = 60;
  static final int STEP = 20;
  /** 이름이 그대로 맞은 파일은 묶음을 이만큼 더 크게 보낸다. */
  static final int NAME_WINDOW = 160;
  /** 어느 것인지 적지 않은 같은 이름의 파일을 모두 보내는 한도와, 붙여 넣은 코드 · 스택 트레이스에서 고르는 파일 수의 한도. */
  private static final int SAME_NAME = 3;
  private static final int NAMED_FILES = 5;
  /** 고르지 못한 이름 하나에 알리는 경로 수. */
  private static final int UNCLEAR = 8;
  /** 답이 부르는 함수로 볼 만한, 같은 이름의 정의 수. */
  private static final int LIKELY = 6;
  /** 누구의 메서드인지 모르는 이름을 정의한 파일이 이보다 많으면 고르지 않는다. */
  private static final int UNSURE = 2;
  /** 파일 이름이 질문에 있을 때 더하는 점수(BM25 한 낱말 몫의 몇 배). */
  static final double NAME_BOOST = 8;
  /** 규칙 파일의 「먼저 볼 곳」 에 든 파일의 점수를 올리는 배수. */
  private static final double FIRST_BOOST = 1.5;
  /** 맨 앞 파일 점수의 이 비율이 안 되는 파일은 보내지 않는다. */
  private static final double SCORE_CUT = 0.4;
  /** 한글로만 물었을 때 파일에 들어 있어야 하는 질문 낱말의 비율(드문 낱말일수록 무겁게). */
  private static final double COVER_CUT = 0.6;
  /** 옛 소스(EUC-KR · MS949). */
  private static final java.nio.charset.Charset LEGACY = java.nio.charset.Charset.forName("MS949");
  private static final double K1 = 1.2;
  private static final double B = 0.75;
  private static final int MIN_WORD = 2;
  /** 색인에 한글 낱말이 이만큼은 있어야 없는 낱말을 가린다. */
  private static final int KOREAN_ENOUGH = 10;
  private static final int MAX_WORD = 48;
  private static final Pattern IDENT = Pattern.compile("[A-Za-z_$][A-Za-z0-9_$]*");
  private static final Pattern HANGUL = Pattern.compile("[가-힣]+");
  private static final Pattern CAMEL = Pattern.compile("(?<=[a-z0-9])(?=[A-Z])|(?<=[A-Z])(?=[A-Z][a-z])|_+|\\$");
  /** 거의 모든 소스에 나와 찾는 데 쓸모가 없는 낱말(색인 크기를 줄인다). */
  private static final Set<String> STOP = Set.of(
    "public", "private", "protected", "static", "final", "void", "return", "import", "package", "class", "new", "this", "null", "true",
    "false", "if", "else", "for", "while", "int", "long", "string", "boolean", "the", "of", "and", "to", "in", "is", "var", "let", "const",
    "function", "export", "default", "from", "java", "util", "lang", "org", "com", "get", "set", "value", "id", "name", "type", "div",
    "span", "template", "script", "style", "props", "data", "xml", "version", "encoding", "utf", "param", "throws", "try", "catch");

  /** 질문에만 나오는 말: 소스 · 언어를 두루 가리키거나 부탁하는 말이라 찾을 낱말로 쓰지 않는다. */
  private static final Set<String> ASK_STOP = Set.of(
    "vue", "react", "js", "ts", "javascript", "typescript", "jsp", "html", "css", "json", "sql", "yml", "spring", "mybatis", "ai", "api", "npe", "ide", "moa");
  /** 앞 묶음은 그 말로 시작하면, 뒤 묶음(이름씨)은 조사 · 하다 꼴만 붙었을 때만 뺀다(수정이력 · 처리상태는 찾을 낱말이다). */
  private static final Pattern ASK_KOREAN = Pattern.compile(
    "(이거|이게|이건|이것|이걸|이렇게|그거|그게|그건|그것|그럼|그리고|그런데|근데|저거|여기|거기|왜|어떻게|어디|어느|어떤|뭐|뭘|무엇|무슨|안녕|"
    + "안돼|안되|알려|고쳐|고치|해줘|해주|주세요|만들|찾아|보여|봐줘|바꿔|읽어|읽는|있는|있어|없어|하는|하면|이면|되는|되나|나와|나오).*"
    + "|(설명|수정|부탁|가능|부분|코드|소스|파일|쿼리|에러|오류|원인|이유|방법|이상|문제|테스트|동작|처리|현재|지금|전체)"
    + "(이|가|을|를|은|는|도|의|에|에서|에는|로|으로|만|랑|이랑|하고|좀|야|인데|[해하할한돼되됐된].*)?"
    + "|.|에서|으로|까지|부터|이랑|에는|인데|는데|할까|인가|나요");

  /** 이름씨 뒤에 붙는 조사와, 풀이말의 끝. */
  private static final Pattern JOSA = Pattern.compile("(?<=[가-힣]{2})(?:에서는|에서|으로|에는|까지|부터|이랑|하고|[이가을를은는의에도로만랑과와])$");
  private static final Pattern VERB = Pattern.compile(".*(?:는지|은지|줘|주세요|하게|되게|하고|하면|되면|해서|해야|한다|하는|되는|된|할|될|지난|남은|같이|함께|계산|표시|추가|변경|보이|보여|열려|열리|열면|닫히|닫혀|나오|나와|생기|생겨|들어|누르|눌러|클릭|안\\s*되|느려|빨리|갑자기|자꾸|계속|항상|가끔|나는|나지|뜨는|뜨지|떠서).*");

  /** 계산해서 보이거나 화면에 새로 만드는 것을 부르는 말. 소스에 없어도 이상하지 않다. */
  private static final Pattern MADE = Pattern.compile(".*(?:일수|건수|개수|횟수|여부|합계|소계|총계|누계|평균|비율|순위|순번|경과|초과|미만|이상|이하|버튼|화면|목록|팝업|탭|칼럼|컬럼|필드|배지|아이콘|색|색상|글자|굵게|필터|정렬|검색|조회|조건|페이징|엑셀|다운로드|업로드|체크박스|콤보|메시지|알림|경고|오늘|어제|내일|기준|기능|옆|맨|왼쪽|오른쪽|위쪽|아래쪽|새로|모두|모든|각각|함수|메서드|유틸|클래스|테이블)");

  /** 시키는 일을 부르는 말. 「속도 개선해줘」 의 속도 · 개선은 소스에 없어도 된다. */
  private static final Pattern WORK = Pattern.compile("(?:속도|성능|개선|향상|튜닝|최적화|인덱스|실행계획|느린|빠르게|분석|설명|검토|리뷰|점검|확인|리팩토링|리팩터링|정리|간단|간결|주석|버그|결함|예외|널|필수|체크|검증|유효성|밸리데이션|로그|중복|누락|삭제|제거|적용|보완|대응|해결|방지|통일|분리|이름|내용|결과|값|관련|사용|하나|그대로|똑같이|비슷하게|이어서|마저|아까|위에|아래|앞에|다시|한번|제발|빨리|먼저|추천|제안|예시|샘플|흐름|구조|로직|소스코드|프로시저|트랜잭션|페이지|라인|단계|개발|기존|원본|신규|두고|놔두고|말고|상세|등록|저장|초기화|인쇄|출력|닫기|선택|입력|모달|토스트|툴팁|첨부|미리보기|새로고침|로딩|스피너|드롭다운)(?:하게|하도록|되게|되도록)?");

  /** 찾은 조각: 루트 기준 경로(루트가 여럿이면 루트 폴더 이름부터) · 줄 범위(1부터) · 글. */
  public record Hit(String path, int fromLine, int toLine, String text) {}

  /** 다시 읽은 결과: 지금 색인한 파일 수 · 이번에 다시 읽은 수 · 한도를 넘어 건너뛴 수. */
  public record Stats(int files, int read, int skipped) {}

  private record Doc(Path path, String relative, long size, long modified, int length) {}

  private static final class Postings {
    int[] a = new int[4];
    int n;

    void add(int doc, int tf) {
      if (n + 2 > a.length) a = Arrays.copyOf(a, a.length * 2);
      a[n++] = doc;
      a[n++] = tf;
    }
  }

  private final List<Path> roots;
  private final List<Doc> docs = new ArrayList<>();
  private final Map<Path, Integer> byPath = new HashMap<>();
  private final Set<Integer> dead = new HashSet<>();
  private final Map<String, Postings> postings = new HashMap<>();
  private long totalLength;
  private long refreshedAt;
  private boolean built;
  /** 한도를 넘어 색인하지 못한 파일이 있다. */
  private boolean partial;
  /** 너무 커서 색인하지 않은 자바 · XML · SQL. 이름이 있는지 볼 때만 읽는다. */
  private final Set<Path> large = new LinkedHashSet<>();

  public AiSource(List<Path> roots) {
    this.roots = List.copyOf(roots);
  }

  public List<Path> roots() { return roots; }

  public synchronized boolean built() { return built; }

  /** 마지막으로 다시 읽은 지 maxAgeMillis 가 지났으면(처음이면) 다시 읽는다. */
  public synchronized Stats refreshIfOlder(long maxAgeMillis, BooleanSupplier cancelled, Consumer<String> progress) throws IOException {
    if (built && System.currentTimeMillis() - refreshedAt < maxAgeMillis) return new Stats(docs.size() - dead.size(), 0, 0);
    return refresh(cancelled, progress);
  }

  /** 루트들을 훑어 새 파일 · 바뀐 파일을 읽고 사라진 파일을 뺀다. 지운 파일 몫이 많아지면 처음부터 다시 만든다. */
  public synchronized Stats refresh(BooleanSupplier cancelled, Consumer<String> progress) throws IOException {
    if (dead.size() > docs.size() / 3 + 1000) clear();
    Set<Path> seen = new HashSet<>();
    int[] read = {0};
    int[] skipped = {0};
    large.clear();
    for (Path root : roots) {
      if (!Files.isDirectory(root)) continue;
      Files.walkFileTree(root, new SimpleFileVisitor<>() {
        @Override
        public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
          if (cancelled.getAsBoolean()) return FileVisitResult.TERMINATE;
          return !dir.equals(root) && SKIP_DIRS.contains(dir.getFileName().toString()) ? FileVisitResult.SKIP_SUBTREE : FileVisitResult.CONTINUE;
        }

        @Override
        public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
          if (attrs.isRegularFile() && attrs.size() > MAX_FILE_BYTES && attrs.size() <= LARGE_BYTES && NAMED.contains(extension(file))) large.add(file);
          if (!attrs.isRegularFile() || attrs.size() > MAX_FILE_BYTES || !EXTS.contains(extension(file))) return FileVisitResult.CONTINUE;
          seen.add(file);
          Integer id = byPath.get(file);
          long modified = attrs.lastModifiedTime().toMillis();
          if (id != null) {
            Doc d = docs.get(id);
            if (d.size() == attrs.size() && d.modified() == modified) return FileVisitResult.CONTINUE;
            remove(id);
          }
          if (byPath.size() >= MAX_FILES) {
            skipped[0]++;
            return FileVisitResult.CONTINUE;
          }
          try {
            add(file, (roots.size() > 1 ? root.getFileName() + "/" : "") + root.relativize(file).toString().replace('\\', '/'), attrs.size(), modified, read(file));
            read[0]++;
            if (read[0] % 500 == 0) progress.accept("소스 인덱싱 중… " + read[0] + "개");
          }
          catch (IOException e) {
            // 읽을 수 없는 파일(잠김 · 권한)은 건너뛴다. 다음에 다시 읽을 때 또 본다.
            AiCuts.note("건너뜀", "색인하다 읽지 못한 파일: " + file);
          }
          return FileVisitResult.CONTINUE;
        }

        @Override
        public FileVisitResult visitFileFailed(Path file, IOException e) {
          return FileVisitResult.CONTINUE;
        }
      });
      if (cancelled.getAsBoolean()) return new Stats(byPath.size(), read[0], skipped[0]);
    }
    for (Path p : new ArrayList<>(byPath.keySet())) if (!seen.contains(p)) remove(byPath.get(p));
    built = true;
    partial = skipped[0] > 0;
    refreshedAt = System.currentTimeMillis();
    return new Stats(byPath.size(), read[0], skipped[0]);
  }

  private void clear() {
    docs.clear();
    byPath.clear();
    dead.clear();
    postings.clear();
    totalLength = 0;
  }

  private void remove(int id) {
    Doc d = docs.get(id);
    dead.add(id);
    byPath.remove(d.path());
    totalLength -= d.length();
  }

  private void add(Path file, String relative, long size, long modified, String text) {
    Map<String, Integer> tf = words(text);
    int length = 0;
    for (int n : tf.values()) length += n;
    int id = docs.size();
    docs.add(new Doc(file, relative, size, modified, length));
    byPath.put(file, id);
    totalLength += length;
    for (Map.Entry<String, Integer> e : tf.entrySet()) postings.computeIfAbsent(e.getKey(), k -> new Postings()).add(id, e.getValue());
  }

  /**
   * 「# 파일 붙이기」 후보: 루트 기준 경로(대소문자 무시)에 q 의 띄어 쓴 낱말이 모두 든 색인 파일. 파일 이름이 첫 낱말로 시작하는 것을 앞에,
   * 그다음 짧은 경로 순으로 limit 개.
   */
  public synchronized List<String> names(String q, int limit) {
    String[] parts = q.strip().toLowerCase(Locale.ROOT).split("\\s+");
    List<String> starts = new ArrayList<>();
    List<String> rest = new ArrayList<>();
    for (Integer id : byPath.values()) {
      String rel = docs.get(id).relative();
      String low = rel.toLowerCase(Locale.ROOT);
      boolean all = true;
      for (String w : parts) if (!low.contains(w)) all = false;
      if (!all) continue;
      String name = low.substring(low.lastIndexOf('/') + 1);
      (name.startsWith(parts[0]) ? starts : rest).add(rel);
    }
    Comparator<String> order = Comparator.comparingInt(String::length).thenComparing(Comparator.naturalOrder());
    starts.sort(order);
    rest.sort(order);
    starts.addAll(rest);
    return starts.size() > limit ? new ArrayList<>(starts.subList(0, limit)) : starts;
  }

  /** 색인에 있는 파일 하나(루트 기준 경로). 색인에 없는 경로는 null(루트 밖 파일을 읽지 않게). */
  public synchronized Path file(String relative) {
    for (Integer id : byPath.values()) {
      Doc d = docs.get(id);
      if (d.relative().equals(relative)) return d.path();
    }
    return null;
  }

  /** UTF-8 로 읽고, 깨지는 바이트가 있으면(옛 EUC-KR 소스) MS949 로 다시 읽는다. */
  public static String read(Path file) throws IOException {
    byte[] bytes = Files.readAllBytes(file);
    try {
      return StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
        .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString();
    }
    catch (java.nio.charset.CharacterCodingException e) {
      return new String(bytes, LEGACY);
    }
  }

  /** 이름이 색인한 소스 어디엔가 있는가(대소문자 무시). 색인이 온전하지 않거나 색인하지 않는 낱말이면 없다고 할 수 없어 true. */
  public synchronized boolean has(String name) {
    String w = name.toLowerCase(Locale.ROOT);
    if (!built || partial || w.length() < MIN_WORD || w.length() > MAX_WORD || STOP.contains(w) || !IDENT.matcher(w).matches()) return true;
    if (postings.containsKey(w) && !documents(w).isEmpty()) return true;
    Pattern p = Pattern.compile("(?i)(?<![\\w$])" + Pattern.quote(w) + "(?![\\w$])");
    for (Path f : large) {
      try {
        if (p.matcher(read(f)).find()) return true;
      }
      catch (IOException e) {
        return true;
      }
    }
    return false;
  }

  /** 영문 이름 name 이 든, 확장자가 exts 인 파일들. limit 개가 넘으면 어느 것인지 알 수 없어 빈 목록. */
  public synchronized List<Path> with(String name, List<String> exts, int limit) {
    String w = name.toLowerCase(Locale.ROOT);
    List<Path> out = new ArrayList<>();
    if (postings.containsKey(w)) for (int doc : documents(w)) if (exts.contains(extension(docs.get(doc).path()))) out.add(docs.get(doc).path());
    return out.size() > limit ? List.of() : out;
  }

  /** 질문의 한글 낱말 가운데 소스 어디에도 안 나오는 것. all 은 하나도 안 나왔는가: 다른 것을 묻는 질문일 수 있다. */
  public record Absent(List<String> words, boolean all) {
    static final Absent NONE = new Absent(List.of(), false);
  }

  /** 소스에 한글이 거의 없어 견줄 수 없으면 빈 목록. */
  public synchronized Absent absent(String question) {
    int korean = 0;
    for (String w : postings.keySet()) if (HANGUL.matcher(w).lookingAt() && ++korean == KOREAN_ENOUGH) break;
    if (!built || partial || korean < KOREAN_ENOUGH) return Absent.NONE;
    Set<String> out = new LinkedHashSet<>();
    boolean any = false;
    Matcher m = HANGUL.matcher(question);
    while (m.find()) {
      String word = JOSA.matcher(m.group()).replaceFirst("");
      if (word.length() < MIN_WORD || ASK_KOREAN.matcher(m.group()).matches() || VERB.matcher(m.group()).matches() || MADE.matcher(word).matches() || WORK.matcher(word).matches() || WORK.matcher(m.group()).matches()) continue;
      Set<Integer> in = null;
      for (int k = 0; k + 2 <= word.length(); k++) {
        String part = word.substring(k, k + 2);
        Set<Integer> has = postings.containsKey(part) ? new HashSet<>(documents(part)) : Set.of();
        if (in == null) in = new HashSet<>(has);
        else in.retainAll(has);
      }
      if (in.isEmpty()) out.add(word);
      else any = true;
    }
    return new Absent(List.copyOf(out), !out.isEmpty() && !any);
  }

  /** 질문과 가장 관련 있는 조각들. 글 길이 합이 limit(글자)를 넘지 않게 자른다. 색인이 없거나 관련이 뚜렷한 파일이 없으면 빈 목록. */
  public List<Hit> search(String query, int limit) {
    return search(query, limit, Set.of());
  }

  /** 질문에 나온 영문 이름(소문자): 클래스 · 메서드 · 테이블일 수 있는 것. part-list 는 하나로 본다. */
  public static Set<String> names(String question) {
    Set<String> out = new HashSet<>();
    Matcher m = AiMention.NAME.matcher(question);
    while (m.find()) if (askable(m.group())) out.add(m.group().toLowerCase(Locale.ROOT));
    return out;
  }

  /** 찾을 만한 이름인가. 언어를 두루 가리키는 말 · 짧은 말은 아니다. */
  static boolean askable(String name) {
    String low = name.toLowerCase(Locale.ROOT);
    return low.length() > MIN_WORD && !STOP.contains(low) && !ASK_STOP.contains(low);
  }

  /** 파일 이름(확장자 뺀 것)이 names 에 있는가. */
  public static boolean named(Path file, Set<String> names) {
    return names.contains(baseName(file).toLowerCase(Locale.ROOT));
  }

  /**
   * 질문이 말한 파일들.
   *
   * @param files   적힌 차례로, 파일과 그 안에서 물은 메서드 · 쿼리(소문자)
   * @param certain 확장자나 클래스 · 메서드 이름으로 분명히 말했는가
   * @param unclear 이름이 같은 파일이 여럿이라 고르지 못한 것: 이름과 경로들
   */
  public record Asked(Map<Path, Set<String>> files, boolean certain, Map<String, List<String>> unclear) {}

  /** 질문에 이름이 나온 파일들. */
  public List<Path> named(String question) { return List.copyOf(asked(question, null).files().keySet()); }

  /**
   * 질문이 말한 파일들. 확장자까지 적었으면 그 파일만, 메서드 · 쿼리 이름만 적었으면 그것을 정의한 파일을 고른다. 몇 개든 뺀 것 없이.
   * 이름이 같은 파일이 여럿이면 질문에 적은 폴더로, 없으면 같이 말한 파일(없으면 보고 있는 open)과 가까운 것으로 고른다.
   * 붙여 넣은 코드의 이름과 한 낱말(index · 업무 용어)은 NAMED_FILES 개를 넘으면 파일을 고른 말이 아니다.
   */
  public synchronized Asked asked(String question, Path open) {
    AiMention.Read read = AiMention.of(question);
    Map<String, List<Path>> byName = new HashMap<>();
    Map<String, List<Path>> byBase = new HashMap<>();
    for (Path p : byPath.keySet()) {
      byName.computeIfAbsent(p.getFileName().toString().toLowerCase(Locale.ROOT), k -> new ArrayList<>()).add(p);
      byBase.computeIfAbsent(baseName(p).toLowerCase(Locale.ROOT), k -> new ArrayList<>()).add(p);
    }
    Asked out = new Asked(new LinkedHashMap<>(), !read.files().isEmpty() || !read.names().isEmpty(), new LinkedHashMap<>());
    // 하나뿐인 것부터 골라, 여럿인 이름을 그 가까이에서 고른다.
    List<Path> sure = new ArrayList<>();
    for (AiMention.Mention m : read.files()) if (byName.getOrDefault(m.name().toLowerCase(Locale.ROOT), List.of()).size() == 1) sure.addAll(byName.get(m.name().toLowerCase(Locale.ROOT)));
    for (AiMention.Mention m : read.names()) if (byBase.getOrDefault(m.name().toLowerCase(Locale.ROOT), List.of()).size() == 1) sure.addAll(byBase.get(m.name().toLowerCase(Locale.ROOT)));
    if (sure.isEmpty() && open != null) sure.add(open);
    for (AiMention.Mention m : read.files()) for (Path p : choose(m, byName.getOrDefault(m.name().toLowerCase(Locale.ROOT), List.of()), sure, out)) out.files().putIfAbsent(p, new HashSet<>());
    List<AiMention.Mention> members = new ArrayList<>();
    for (AiMention.Mention m : read.names()) {
      List<Path> same = byBase.getOrDefault(m.name().toLowerCase(Locale.ROOT), List.of());
      if (same.isEmpty()) members.add(m);
      // Order.java 를 적었으면 Order 는 그 파일이다.
      else if (same.stream().noneMatch(out.files()::containsKey)) for (Path p : spread(m, same, sure, out)) out.files().putIfAbsent(p, new HashSet<>());
    }
    for (AiMention.Mention m : read.weak()) {
      if (!Character.isUpperCase(m.name().charAt(0))) continue;
      List<Path> same = new ArrayList<>();
      for (Path p : byBase.getOrDefault(m.name().toLowerCase(Locale.ROOT), List.of())) if (baseName(p).equals(m.name())) same.add(p);
      if (same.stream().noneMatch(out.files()::containsKey)) for (Path p : spread(m, same, sure, out)) out.files().putIfAbsent(p, new HashSet<>());
    }
    if (sure.isEmpty()) sure.addAll(out.files().keySet());
    for (AiMention.Mention m : members) defined(m, sure, out);
    int frames = 0;
    for (AiMention.Mention m : read.frames()) {
      List<Path> same = byName.getOrDefault(m.name().toLowerCase(Locale.ROOT), List.of());
      if (same.size() == 1 && frames < NAMED_FILES && out.files().putIfAbsent(same.get(0), new HashSet<>()) == null) frames++;
    }
    loose(read.pasted(), byBase, out);
    if (out.files().isEmpty()) loose(read.weak(), byBase, out);
    return out;
  }

  /** 이름이 같은 파일들을 확장자마다 나눠 고른다. */
  private List<Path> spread(AiMention.Mention m, List<Path> same, List<Path> near, Asked out) {
    Map<String, List<Path>> kinds = new TreeMap<>();
    for (Path p : same) kinds.computeIfAbsent(p.getFileName().toString().toLowerCase(Locale.ROOT), k -> new ArrayList<>()).add(p);
    List<Path> all = new ArrayList<>();
    for (List<Path> kind : kinds.values()) all.addAll(choose(m, kind, near, out));
    return all;
  }

  /** same 가운데 말한 것. 고르지 못하면 unclear 에 적고 빈 목록. */
  private List<Path> choose(AiMention.Mention m, List<Path> same, List<Path> near, Asked out) {
    if (same.size() < 2) return same;
    List<Path> use = told(m, same);
    if (use.size() > SAME_NAME) use = closest(use, near);
    use = new ArrayList<>(use);
    use.sort(null);
    if (use.size() <= SAME_NAME) return use;
    List<String> paths = new ArrayList<>();
    for (Path p : use) if (paths.size() < UNCLEAR) paths.add(relative(p));
    out.unclear().put(m.name(), paths);
    return List.of();
  }

  /** 이름 앞이나 같은 문단에 적은 폴더의 것. 적은 폴더가 없으면 same 그대로. */
  private static List<Path> told(AiMention.Mention m, List<Path> same) {
    if (!m.folder().isEmpty()) {
      String[] want = m.folder().split("/");
      int best = 0;
      List<Path> out = new ArrayList<>();
      for (Path p : same) {
        int n = 0;
        for (Path d = p.getParent(); d != null && d.getFileName() != null && n < want.length && d.getFileName().toString().equalsIgnoreCase(want[want.length - 1 - n]); d = d.getParent()) n++;
        if (n == 0 || n < best) continue;
        if (n > best) out.clear();
        best = n;
        out.add(p);
      }
      if (!out.isEmpty()) return out;
    }
    Set<String> said = new HashSet<>();
    Matcher n = AiMention.NAME.matcher(m.block());
    while (n.find()) said.add(n.group());
    // 모두에게 있는 폴더는 고르는 데 쓰지 못한다.
    List<Set<String>> folders = new ArrayList<>();
    Set<String> common = null;
    for (Path p : same) {
      Set<String> own = new HashSet<>();
      for (Path d = p.getParent(); d != null && d.getFileName() != null; d = d.getParent()) own.add(d.getFileName().toString().toLowerCase(Locale.ROOT));
      folders.add(own);
      if (common == null) common = new HashSet<>(own);
      else common.retainAll(own);
    }
    for (Set<String> own : folders) {
      own.removeAll(common);
      own.retainAll(said);
    }
    List<Path> out = new ArrayList<>();
    for (int k = 0; k < same.size(); k++) {
      Set<String> own = folders.get(k);
      boolean less = own.isEmpty();
      for (Set<String> o : folders) less |= o.size() > own.size() && o.containsAll(own);
      if (!less) out.add(same.get(k));
    }
    return out.isEmpty() ? same : out;
  }

  /** near 가운데 하나와 폴더가 가장 많이 겹치는 것들. 저장소만 같으면 가까운 것이 아니다. */
  private List<Path> closest(List<Path> files, List<Path> near) {
    int best = 0;
    List<Path> out = new ArrayList<>();
    for (Path p : files) {
      int n = 0;
      for (Path o : near) n = Math.max(n, shared(p, o));
      if (n == 0 || n < best) continue;
      if (n > best) out.clear();
      best = n;
      out.add(p);
    }
    return out.isEmpty() ? files : out;
  }

  /** 색인한 폴더 아래로 같은 폴더 수. */
  private int shared(Path a, Path b) {
    for (Path r : roots) {
      if (!a.startsWith(r) || !b.startsWith(r)) continue;
      Path x = r.relativize(a).getParent();
      Path y = r.relativize(b).getParent();
      int n = 0;
      while (x != null && y != null && n < x.getNameCount() && n < y.getNameCount() && x.getName(n).equals(y.getName(n))) n++;
      return n;
    }
    return 0;
  }

  /** 메서드 · 쿼리 이름만 적었으면 그것을 정의한 파일. 이미 고른 파일에 있으면 그 파일의 것이다. */
  private void defined(AiMention.Mention m, List<Path> near, Asked out) {
    String low = m.name().toLowerCase(Locale.ROOT);
    if (!postings.containsKey(low) || m.name().equals(m.name().toUpperCase(Locale.ROOT))) return;
    List<Path> found = new ArrayList<>();
    for (int doc : documents(low)) if (defines(docs.get(doc).path(), m.name())) found.add(docs.get(doc).path());
    boolean own = false;
    for (Path p : found) {
      Set<String> uses = out.files().get(p);
      if (uses != null) uses.add(low);
      own |= uses != null;
    }
    if (own || found.isEmpty()) return;
    List<Path> use = told(m, found);
    if (use.size() > 1) use = closest(use, near);
    if (use.size() > NAMED_FILES) {
      AiCuts.note("이름이 있는 파일 " + NAMED_FILES + "개", "「" + m.name() + "」 이 파일 " + use.size() + "개에 있어 어느 것인지 몰라 고르지 않음");
      return;
    }
    use = new ArrayList<>(use);
    use.sort(null);
    for (Path p : use) out.files().computeIfAbsent(p, k -> new HashSet<>()).add(low);
  }

  /** file 에 name 의 메서드 · 함수 · 쿼리가 있는가. */
  static boolean defines(Path file, String name) {
    String text;
    try {
      text = read(file);
    }
    catch (IOException e) {
      return false;
    }
    return defines(extension(file), text, name);
  }

  /** ext 파일의 글 text 에 name 의 메서드 · 함수 · 쿼리가 있는가. */
  static boolean defines(String ext, String text, String name) {
    if (!text.contains(name)) return false;
    String quoted = Pattern.quote(name);
    return switch (ext) {
      case "java", "kt" -> Pattern.compile("(?m)^[ \\t]*(?!(?:return|new|throw|else|case|await)\\b)(?:@\\w+(?:\\([^)\\n]*\\))?[ \\t]+)*(?:[\\w$.<>\\[\\],?&]+[ \\t]+)+" + quoted + "[ \\t]*\\(").matcher(text).find();
      case "xml" -> Pattern.compile("<(?:select|insert|update|delete|sql|resultMap)\\b[^>]*?\\bid\\s*=\\s*\"" + quoted + "\"").matcher(text).find();
      case "vue", "js", "ts", "jsx", "tsx", "mjs", "cjs" -> FrontFlow.defines(text, name);
      default -> false;
    };
  }

  /** calls 가운데 프로젝트에 정의가 있는 것: 이름 → 정의한 파일들. 정의가 LIKELY 개를 넘으면(init · handleClick 따위) 어느 것인지 알 수 없어 뺀다. */
  public synchronized Map<String, List<Path>> definitions(List<AiGaps.Call> calls) {
    Map<String, List<Path>> out = new LinkedHashMap<>();
    for (AiGaps.Call c : calls) {
      String low = c.name().toLowerCase(Locale.ROOT);
      if (!postings.containsKey(low)) continue;
      List<Integer> in = documents(low);
      List<Path> found = new ArrayList<>();
      for (int doc : in) if (found.size() <= LIKELY && defines(docs.get(doc).path(), c.name())) found.add(docs.get(doc).path());
      // service.saveOrder → 앞에 적은 이름의 파일이 있으면 그것.
      List<Path> own = new ArrayList<>();
      for (Path p : found) if (!c.owner().isEmpty() && baseName(p).toLowerCase(Locale.ROOT).startsWith(c.owner().toLowerCase(Locale.ROOT))) own.add(p);
      if (!own.isEmpty()) found = own;
      // 앞에 적은 이름으로 못 가린 이름은 정의가 UNSURE 개 안일 때만 그 파일로 본다(getCode · from 처럼 여러 곳에 있는 이름은 엉뚱한 파일이다).
      else if (found.size() > UNSURE) {
        AiCuts.note("이름의 정의 " + UNSURE + "개", "「" + c.name() + "」 의 정의가 " + (found.size() > LIKELY ? LIKELY + "개보다 많아" : found.size() + "개여서") + " 어느 것인지 몰라 보내지 않음");
        continue;
      }
      if (!found.isEmpty() && found.size() <= LIKELY) out.put(c.name(), found);
    }
    return out;
  }

  private static final Pattern LIKE = Pattern.compile("((?:[\\w가-힣·-]+[ \\t]+){0,3}[\\w가-힣·-]+?)[ \\t]*(?:처럼|(?:와|과|이랑|랑)[ \\t]*(?:똑같이|같이|똑같은|동일하게|동일한|같은[ \\t]*(?:방식|모양|방법|식))|(?:을|를)[ \\t]*(?:참고|본떠|따라))");
  /** 다른 기능이 아니라 지금 · 앞의 것을 가리키는 말. */
  private static final Pattern NOT_LIKE = Pattern.compile("지금|현재|위|아래|이|그|저|예전|이전|기존|전|앞|원래|평소|다음|이것|그것|아까|방금|보통|일반");
  private static final Pattern LATIN = Pattern.compile("[A-Za-z0-9]{2,}");
  private static final int LIKE_FILES = 2;

  /** 「4M 목록처럼」 「주문 화면과 같은 방식으로」 라고 한 본보기의 파일과, 그 안에서 볼 메서드 · 쿼리(소문자). 같은 문단에 적은 파일과 확장자가 같고 문단의 이름이 많이 나오는 것. except 는 이미 고른 파일들. */
  public synchronized Map<Path, Set<String>> likes(String question, Set<Path> except) {
    Map<Path, Set<String>> out = new LinkedHashMap<>();
    for (String block : AiMention.blocks(question)) {
      Matcher m = LIKE.matcher(block);
      while (m.find()) {
        if (out.size() >= LIKE_FILES) {
          AiCuts.note("본보기 " + LIKE_FILES + "개", "더 찾지 않은 본보기: " + m.group(1));
          break;
        }
        // 파일 · 클래스 이름으로 말한 본보기는 이미 이름으로 골랐다.
        String last = m.group(1).replaceFirst(".*\\s", "");
        int at = m.end(1) - last.length();
        boolean named = at > 0 && block.charAt(at - 1) == '.' || AiMention.joined(last);
        Path best = named ? null : like(m.group(1), block, except, out);
        if (best != null) out.putIfAbsent(best, busiest(best, AiMention.of(block)));
      }
    }
    return out;
  }

  /** file 에서 문단의 이름이 가장 여럿 나오는 메서드 · 쿼리(소문자). 없으면 빈 묶음. */
  private static Set<String> busiest(Path file, AiMention.Read block) {
    String text;
    try {
      text = read(file);
    }
    catch (IOException e) {
      return Set.of();
    }
    Map<String, Set<String>> has = new LinkedHashMap<>();
    for (List<AiMention.Mention> kind : List.of(block.names(), block.weak())) for (AiMention.Mention m : kind) {
      Matcher at = Pattern.compile("(?i)(?<![\\w$])" + Pattern.quote(m.name()) + "(?![\\w$])").matcher(text);
      while (at.find()) {
        String in = AiLinks.method(text, at.start()).toLowerCase(Locale.ROOT);
        if (!in.isEmpty()) has.computeIfAbsent(in, k -> new HashSet<>()).add(m.name());
      }
    }
    String best = null;
    for (String in : has.keySet()) if (best == null || has.get(in).size() > has.get(best).size()) best = in;
    return best == null ? Set.of() : Set.of(best);
  }

  private Path like(String phrase, String block, Set<Path> except, Map<Path, Set<String>> out) {
    // 가까운 두 낱말만 본보기의 이름이다.
    String[] said = phrase.strip().split("\\s+");
    if (NOT_LIKE.matcher(said[said.length - 1]).matches()) return null;
    String near = String.join(" ", Arrays.copyOfRange(said, Math.max(0, said.length - 2), said.length));
    List<String> latin = new ArrayList<>();
    Matcher m = LATIN.matcher(near);
    while (m.find()) latin.add(m.group().toLowerCase(Locale.ROOT));
    Map<String, Double> idf = new HashMap<>();
    int live = docs.size() - dead.size();
    Set<String> korean = words(String.join(" ", HANGUL.matcher(near).results().map(r -> r.group()).toList())).keySet();
    Set<String> names = new LinkedHashSet<>();
    for (String n : names(block)) if (!latin.contains(n)) names.add(n);
    Set<String> exts = new HashSet<>();
    for (AiMention.Mention f : AiMention.of(block).files()) exts.add(f.name().substring(f.name().lastIndexOf('.') + 1).toLowerCase(Locale.ROOT));
    Map<Integer, Double> score = new HashMap<>();
    for (Set<String> kind : List.of(korean, names)) for (String w : kind) {
      if (!postings.containsKey(w)) continue;
      List<Integer> in = documents(w);
      double v = Math.log(1 + (live - in.size() + 0.5) / (in.size() + 0.5));
      idf.put(w, v);
      for (int doc : in) score.merge(doc, v, Double::sum);
    }
    Path best = null;
    double top = 0;
    for (Map.Entry<Integer, Double> e : score.entrySet()) {
      Doc d = docs.get(e.getKey());
      if (except.contains(d.path()) || out.containsKey(d.path()) || !exts.isEmpty() && !exts.contains(extension(d.path()))) continue;
      String path = d.relative().toLowerCase(Locale.ROOT);
      double v = e.getValue();
      // 4M · MCO 는 폴더나 파일 이름에 있어야 그 기능이다.
      if (!latin.stream().allMatch(path::contains)) continue;
      if (latin.isEmpty() && korean.stream().noneMatch(w -> postings.containsKey(w) && documents(w).contains(e.getKey()))) continue;
      if (v > top || v == top && best != null && d.path().compareTo(best) < 0) {
        top = v;
        best = d.path();
      }
    }
    return best;
  }

  /** 붙여 넣은 코드의 이름 · 한 낱말이 가리키는 파일. 많으면 파일을 고른 말이 아니다. */
  private void loose(List<AiMention.Mention> names, Map<String, List<Path>> byBase, Asked out) {
    Set<Path> found = new LinkedHashSet<>();
    for (AiMention.Mention m : names) {
      int dot = m.name().indexOf('.');
      String base = dot < 0 ? m.name() : m.name().substring(0, dot);
      List<Path> same = new ArrayList<>(byBase.getOrDefault(base.toLowerCase(Locale.ROOT), List.of()));
      // MCO 는 mco.ts 가 아니라 업무 용어다.
      if (base.equals(base.toUpperCase(Locale.ROOT))) same.removeIf(p -> !baseName(p).equals(base));
      if (dot >= 0) same.removeIf(p -> !p.getFileName().toString().equalsIgnoreCase(m.name()));
      same.sort(null);
      if (same.size() <= SAME_NAME) found.addAll(same);
    }
    if (found.size() <= NAMED_FILES) for (Path p : found) out.files().putIfAbsent(p, new HashSet<>());
  }

  /**
   * 이름이 file 과 이어진 파일들의 경로: OrderService → Order 로 시작하는 파일(OrderDto · OrderMapper.xml · OrderList.vue).
   * 이름이 한 낱말이면(index.vue) 폴더 이름으로 본다. 같은 루트의 것 · 짧은 경로부터 limit 개.
   */
  public synchronized List<String> family(Path file, int limit) {
    String stem = stem(baseName(file));
    if (stem.isEmpty() && file.getParent() != null) stem = String.valueOf(file.getParent().getFileName());
    String low = stem.toLowerCase(Locale.ROOT);
    if (low.length() <= MIN_WORD) return List.of();
    Path home = null;
    for (Path r : roots) if (file.startsWith(r)) home = r;
    List<Path> found = new ArrayList<>();
    for (Path p : byPath.keySet()) if (!p.equals(file) && baseName(p).toLowerCase(Locale.ROOT).startsWith(low)) found.add(p);
    Path own = home;
    found.sort(Comparator.comparing((Path p) -> own == null || !p.startsWith(own)).thenComparing(p -> relative(p).length()).thenComparing(Comparator.naturalOrder()));
    List<String> out = new ArrayList<>();
    for (Path p : found) if (out.size() < limit) out.add(relative(p));
    return out;
  }

  /** 맨 뒤 낱말을 뺀 이름. 한 낱말이면 빈 글. */
  private static String stem(String name) {
    String[] words = name.split("(?<=[a-z0-9])(?=[A-Z])|[_-]");
    return words.length < 2 ? "" : name.substring(0, name.length() - words[words.length - 1].length()).replaceAll("[_-]+$", "");
  }

  /** 색인한 파일의 루트 기준 경로. */
  public synchronized String relative(Path file) {
    Integer doc = byPath.get(file);
    return doc == null ? file.toString() : docs.get(doc).relative();
  }

  /** exclude: 이미 같이 보내서 또 보내지 않을 파일. */
  public List<Hit> search(String query, int limit, Set<Path> exclude) { return search(query, limit, exclude, List.of()); }

  /** first: 비슷하게 맞으면 먼저 볼 폴더들. */
  public synchronized List<Hit> search(String query, int limit, Set<Path> exclude, List<String> first) {
    StringBuilder kept = new StringBuilder();
    Set<String> names = names(query);
    Matcher m = IDENT.matcher(query);
    while (m.find()) {
      if (!ASK_STOP.contains(m.group().toLowerCase(Locale.ROOT))) kept.append(m.group()).append(' ');
    }
    List<String> korean = new ArrayList<>();
    m = HANGUL.matcher(query);
    while (m.find()) if (!ASK_KOREAN.matcher(m.group()).matches()) korean.add(m.group());
    Map<String, Integer> q = words(kept.append(String.join(" ", korean)).toString());
    int live = docs.size() - dead.size();
    if (live == 0 || q.isEmpty()) return List.of();
    double avg = Math.max(1, (double)totalLength / live);
    Map<String, Double> idf = new HashMap<>();
    Map<Integer, Double> score = new HashMap<>();
    double maxIdf = 0;
    for (String w : q.keySet()) {
      Postings p = postings.get(w);
      if (p == null) continue;
      int df = 0;
      for (int k = 0; k < p.n; k += 2) if (!dead.contains(p.a[k])) df++;
      if (df == 0) continue;
      double v = Math.log(1 + (live - df + 0.5) / (df + 0.5));
      idf.put(w, v);
      maxIdf = Math.max(maxIdf, v);
      for (int k = 0; k < p.n; k += 2) {
        int doc = p.a[k];
        if (dead.contains(doc)) continue;
        int tf = p.a[k + 1];
        double norm = tf * (K1 + 1) / (tf + K1 * (1 - B + B * docs.get(doc).length() / avg));
        score.merge(doc, v * norm, Double::sum);
      }
    }
    Set<Integer> containing = new HashSet<>();
    for (String name : names) {
      if (idf.containsKey(name)) containing.addAll(documents(name));
    }
    Set<Integer> named = new HashSet<>();
    for (Map.Entry<Path, Integer> e : byPath.entrySet()) {
      String base = baseName(e.getKey()).toLowerCase(Locale.ROOT);
      if (names.contains(base)) {
        named.add(e.getValue());
        score.merge(e.getValue(), NAME_BOOST * Math.max(1, maxIdf), Double::sum);
      }
    }
    if (!first.isEmpty()) score.replaceAll((doc, v) -> AiRules.under(docs.get(doc).path().toString(), first) ? v * FIRST_BOOST : v);
    Map<Integer, Double> covered = containing.isEmpty() && named.isEmpty() ? covered(korean, idf, live) : null;
    List<Map.Entry<Integer, Double>> ranked = new ArrayList<>(score.entrySet());
    ranked.sort((x, y) -> Double.compare(y.getValue(), x.getValue()));
    List<Hit> out = new ArrayList<>();
    int used = 0;
    double top = -1;
    for (Map.Entry<Integer, Double> e : ranked) {
      if (out.size() >= TOP_FILES || used >= limit) {
        AiCuts.note("찾은 조각 " + TOP_FILES + "개 · " + limit + "자", "점수가 낮은 파일은 보지 않음. 다음 파일: " + docs.get(e.getKey()).relative());
        break;
      }
      boolean related = named.contains(e.getKey())
                        || (covered == null ? containing.contains(e.getKey()) : covered.getOrDefault(e.getKey(), 0.0) >= COVER_CUT);
      if (!related) continue;
      if (top < 0) top = e.getValue();
      if (e.getValue() < top * SCORE_CUT) break;
      if (exclude.contains(docs.get(e.getKey()).path())) continue;
      Doc d = docs.get(e.getKey());
      String text;
      try {
        text = read(d.path());
      }
      catch (IOException ex) {
        AiCuts.note("건너뜀", "읽지 못한 파일: " + d.relative());
        continue;
      }
      Hit h = best(d.relative(), text, idf, named.contains(e.getKey()) ? NAME_WINDOW : WINDOW, limit - used);
      if (h == null) continue;
      out.add(h);
      used += h.text().length();
    }
    return out;
  }

  /** 파일마다 질문의 한글 낱말이 든 비율(0~1). 소스 어디에도 없는 낱말은 가장 드문 낱말로 친다. */
  private Map<Integer, Double> covered(List<String> korean, Map<String, Double> idf, int live) {
    Map<Integer, Double> out = new HashMap<>();
    double total = 0;
    for (String word : new HashSet<>(korean)) {
      Map<Integer, Double> found = new HashMap<>();
      double sum = 0;
      double weight = 0;
      for (String part : words(word).keySet()) {
        Double v = idf.get(part);
        if (v == null) continue;
        sum += v;
        weight = Math.max(weight, v);
        for (int doc : documents(part)) found.merge(doc, v, Double::sum);
      }
      if (sum == 0) {
        total += Math.log(1 + live);
        continue;
      }
      total += weight;
      for (Map.Entry<Integer, Double> e : found.entrySet()) out.merge(e.getKey(), weight * e.getValue() / sum, Double::sum);
    }
    for (Map.Entry<Integer, Double> e : out.entrySet()) e.setValue(e.getValue() / total);
    return out;
  }

  /** 한 번에 찾는 조각 수, 메서드 하나를 통째로 보내는 길이(글자), 긴 메서드에서 맞은 줄 앞뒤로 보내는 줄 수. */
  private static final int GREP = 6;
  private static final int WHOLE = 8_000;
  private static final int AROUND = 40;

  /**
   * AI 가 찾아 달라고 한 글이 글자 그대로 든 곳을, 그 줄이 든 메서드 · 쿼리째로. 이름이 맞는 파일부터.
   * 여러 낱말이면 붙어 있는 곳을, 없으면 모두 든 파일을 찾는다. under 가 있으면 그 폴더들 안에서만 찾는다. 스치기만 한 파일은 넣지 않는다.
   */
  public synchronized List<Hit> grep(String asked, int limit, List<Path> under, Set<String> skip) {
    List<Match> found = matches(asked, under, skip);
    List<Hit> out = new ArrayList<>();
    int used = 0;
    skipped = new ArrayList<>();
    for (Match m : found) {
      Hit h = out.size() >= GREP ? null : around(m.doc().relative(), m.text(), m.at());
      if (h == null || used + h.text().length() > limit) {
        skipped.add(m.doc().relative() + " " + AiLinks.line(m.text(), m.at()) + "줄");
        continue;
      }
      out.add(h);
      used += h.text().length();
    }
    if (!skipped.isEmpty()) AiCuts.note("검색 조각 " + GREP + "곳 · " + limit + "자", "「" + asked + "」 " + skipped.size() + "곳을 보내지 않음: " + String.join(", ", skipped));
    return out;
  }

  private List<String> skipped = List.of();

  /** 바로 앞 grep 이 한도 때문에 보내지 않은 곳(「경로 N줄」). AI 에게 어디에 더 있는지 알리는 데 쓴다. */
  public synchronized List<String> skipped() { return List.copyOf(skipped); }

  /** hit: 「a | b」 · 정규식으로 찾았으면 그 패턴(글자 그대로 찾았으면 null), spans: 쿼리 · 메서드 하나 안에서 여러 줄에 걸쳐 맞은 {시작, 끝}. */
  private record Match(Doc doc, String text, int at, double rank, Pattern hit, List<int[]> spans) {}

  private static final Pattern SCOPE = Pattern.compile("\\s+@\\s+");
  private static final Pattern REGEX_LIKE = Pattern.compile("\\[[^\\]]+]|\\\\[wsdb]|\\.[*+]");

  /** 「글자 @ 파일패턴」 의 패턴에 맞는 경로인가. 패턴은 경로의 어디든 맞으면 되고 「*」 는 아무 글자다. */
  private static Predicate<String> scoped(String asked) {
    String[] cut = SCOPE.split(asked.strip(), 2);
    if (cut.length < 2 || cut[1].isBlank()) return path -> true;
    List<Pattern> globs = new ArrayList<>();
    for (String g : cut[1].strip().split("\\s+")) globs.add(Pattern.compile("(?i)" + String.join(".*", List.of(g.replace('\\', '/').split("\\*", -1)).stream().map(Pattern::quote).toList())));
    return path -> globs.stream().anyMatch(g -> g.matcher(path).find());
  }

  /** 「a | b | c」 의 어느 하나, 또는 정규식. 정규식으로 읽을 수 없는 것은 글자 그대로. wide 에는 여러 줄에 걸쳐 찾을 패턴을 더한다. */
  private static Pattern either(String word, List<AiSpans> wide) {
    List<String> each = new ArrayList<>();
    for (String part : AiSpans.parts(word)) {
      if (REGEX_LIKE.matcher(part).find()) {
        try {
          Pattern.compile(part);
          each.add(part);
          AiSpans.of(part, wide);
          continue;
        }
        catch (java.util.regex.PatternSyntaxException e) {
          // 괄호 짝이 안 맞는 정규식(「(SELECT .*FROM」)은 괄호를 글자로 읽어 한 번 더 본다. 그래도 아니면 글자 그대로 찾는다.
          String plain = part.replaceAll("(?<!\\\\)([()])", "\\\\$1");
          try {
            Pattern.compile(plain);
            each.add(plain);
            AiSpans.of(plain, wide);
            AiCuts.note("대신함", "정규식 「" + part + "」 이 틀려 괄호를 글자로 읽어 찾음: " + e.getDescription());
            continue;
          }
          catch (java.util.regex.PatternSyntaxException again) {
            AiCuts.note("대신함", "정규식 「" + part + "」 이 틀려 글자 그대로 찾음: " + e.getDescription());
          }
        }
      }
      each.add(String.join("\\s*", List.of(part.split("\\s+")).stream().map(Pattern::quote).toList()));
    }
    return Pattern.compile("(?i)" + String.join("|", each));
  }

  /** asked 가 글자 그대로 든 파일들과 처음 나온 자리. 이름이 맞는 파일부터. 「a | b」 는 어느 하나, 「글자 @ *Service.java」 는 그 파일들에서만. 글자 그대로는 없고 정규식 모양이면 정규식으로 찾는다. */
  private List<Match> matches(String asked, List<Path> under, Set<String> skip) {
    Predicate<String> in = scoped(asked);
    String word = SCOPE.split(asked.strip(), 2)[0].strip();
    if (word.isEmpty()) return List.of();
    List<Match> found = word.contains("|") ? List.of() : literal(word, under, skip, in);
    if (!found.isEmpty() || !word.contains("|") && !REGEX_LIKE.matcher(word).find()) return found;
    List<AiSpans> wide = new ArrayList<>();
    Pattern hit = either(word, wide);
    found = new ArrayList<>();
    // shortcut: 색인으로 좁히지 않고 범위 안의 파일을 모두 읽는다, 큰 프로젝트에서 검색 하나가 몇 초를 넘으면 낱말별 색인으로 좁힌다.
    for (Doc d : docs) {
      if (byPath.get(d.path()) == null || docs.get(byPath.get(d.path())) != d || skip.contains(d.relative()) || !in.test(d.relative())) continue;
      if (!under.isEmpty() && under.stream().noneMatch(d.path()::startsWith)) continue;
      String text;
      try {
        text = read(d.path());
      }
      catch (IOException e) {
        // 색인한 뒤 지워진 파일.
        AiCuts.note("건너뜀", "검색하다 읽지 못한 파일: " + d.relative());
        continue;
      }
      List<int[]> spans = AiSpans.find(wide, text, d.relative());
      Matcher m = hit.matcher(text);
      boolean one = m.find();
      if (one || !spans.isEmpty()) found.add(new Match(d, text, one ? m.start() : spans.get(0)[0], hit.matcher(baseName(d.path())).find() ? 2 : 0, hit, spans));
    }
    found.sort(Comparator.comparingDouble(Match::rank).reversed().thenComparing(x -> x.doc().relative()));
    return found;
  }

  private List<Match> literal(String word, List<Path> under, Set<String> skip, Predicate<String> in) {
    String[] parts = word.split("\\s+");
    List<Pattern> each = new ArrayList<>();
    for (String p : parts) each.add(Pattern.compile("(?i)" + Pattern.quote(p)));
    Pattern together = Pattern.compile("(?i)" + String.join("\\s*", List.of(parts).stream().map(Pattern::quote).toList()));
    // 색인은 낱말의 조각이라 후보만 좁힌다. 기호 · 숫자뿐이면 모든 파일을 본다.
    List<Match> found = literal(word, under, skip, in, parts, each, together, holding(word));
    // 색인의 낱말 조각과 다르게 잘린 글자(더 긴 이름의 한 토막)는 색인에 없다. 그때는 모든 파일을 본다.
    return found.isEmpty() ? literal(word, under, skip, in, parts, each, together, Map.of()) : found;
  }

  private List<Match> literal(String word, List<Path> under, Set<String> skip, Predicate<String> in, String[] parts, List<Pattern> each, Pattern together, Map<Path, Double> near) {
    List<Match> found = new ArrayList<>();
    for (Doc d : docs) {
      if (byPath.get(d.path()) == null || docs.get(byPath.get(d.path())) != d || skip.contains(d.relative()) || !in.test(d.relative())) continue;
      if (!under.isEmpty() && under.stream().noneMatch(d.path()::startsWith)) continue;
      if (!near.isEmpty() && near.getOrDefault(d.path(), 0.0) < 1) continue;
      String text;
      try {
        text = read(d.path());
      }
      catch (IOException e) {
        // 색인한 뒤 지워진 파일.
        AiCuts.note("건너뜀", "검색하다 읽지 못한 파일: " + d.relative());
        continue;
      }
      Matcher m = together.matcher(text);
      int at = m.find() ? m.start() : -1;
      boolean all = at >= 0;
      if (!all && parts.length > 1) {
        all = true;
        for (Pattern p : each) {
          Matcher one = p.matcher(text);
          all &= one.find();
          if (all) at = one.start();
        }
      }
      if (!all) continue;
      String base = baseName(d.path());
      double rank = (base.equalsIgnoreCase(word) ? 4 : together.matcher(base).find() ? 2 : 0) + (defines(d.path(), word) ? 2 : 0) + (m.reset().find() ? 1 : 0);
      found.add(new Match(d, text, at, rank, null, List.of()));
    }
    found.sort(Comparator.comparingDouble(Match::rank).reversed().thenComparing(x -> x.doc().relative()));
    return found;
  }

  /** 자리가 모자랄 때 파일마다 글을 적는 줄 수, 줄 번호를 적는 수, 한 줄 길이(글자). */
  private static final int LINES = 6;
  private static final int HIDDEN = 30;
  private static final int LINE = 180;

  private static final int ELSEWHERE = 5;
  /** 줄을 못 적은 파일의 이름을 알리는 길이(글자). */
  private static final int REST_FILES = 1_500;

  /** 범위(「@ 파일」 · under)를 건 검색이 하나도 못 찾았을 때, 범위 밖에서 그 글자가 든 파일들을 알리는 글. 범위가 없었거나 밖에도 없으면 빈 글. */
  public synchronized String elsewhere(String asked, List<Path> under) {
    String[] split = SCOPE.split(asked.strip(), 2);
    if (split.length < 2 && under.isEmpty()) return "";
    List<Match> found = matches(split[0].strip(), List.of(), Set.of());
    if (found.isEmpty()) return "";
    List<String> names = new ArrayList<>();
    for (Match m : found) {
      if (names.size() == ELSEWHERE) break;
      names.add(m.doc().relative());
    }
    return "그 범위에는 없지만 범위 밖 " + found.size() + "개 파일에 있다: " + String.join(", ", names) + (found.size() > names.size() ? " …" : "");
  }

  /** 찾은 곳 하나: 줄 번호(여러 줄에 걸쳤으면 끝 줄까지) · 든 쿼리나 메서드(없으면 빈 글) · 글. */
  private record Line(int from, int to, String in, String text) {}

  /** 글을 얼마나 적는가. 자리에 다 들어가는 첫 번째 것으로 적는다. */
  private enum Detail {
    /** 찾은 곳 모두. */
    ALL("모든 줄"),
    /** 앞의 LINES 줄과, 쿼리 · 메서드마다 처음 나온 줄. */
    EACH("쿼리 · 메서드마다 한 줄"),
    /** 파일마다 한 줄. */
    ONE("파일마다 한 줄");
    final String label;
    Detail(String label) { this.label = label; }
  }

  /**
   * asked 가 든 줄들: 파일마다 「줄 번호 [든 메서드 · 쿼리] 글」. 정규식의 「.*」 는 쿼리 · 메서드 하나 안에서 줄을 넘어간다. 없으면 빈 글.
   * limit 글자에 다 들어가면 모두 적는다. 모자라면 모든 파일을 고르게 줄이고, 글을 못 적은 곳은 줄 번호와 이름을, 못 적은 파일은 이름을 알린다.
   */
  public synchronized String lines(String asked, int limit, List<Path> under) {
    List<Match> found = matches(asked, under, Set.of());
    if (found.isEmpty()) return "";
    String[] parts = SCOPE.split(asked.strip(), 2)[0].strip().split("\\s+");
    List<String> each = new ArrayList<>();
    for (String p : parts) each.add(Pattern.quote(p));
    Pattern together = Pattern.compile("(?i)" + String.join("\\s*", each));
    Pattern any = Pattern.compile("(?i)" + String.join("|", each));
    List<List<Line>> hits = new ArrayList<>();
    int all = 0;
    for (Match m : found) {
      List<Line> one = hits(m, m.hit() != null ? m.hit() : together.matcher(m.text()).find() ? together : any);
      hits.add(one);
      all += one.size();
    }
    for (Detail d : Detail.values()) {
      List<String> blocks = new ArrayList<>();
      int size = 0;
      for (int k = 0; k < found.size(); k++) {
        String one = block(found.get(k).doc().relative(), hits.get(k), d);
        blocks.add(one);
        size += one.length();
      }
      if (size > limit && d != Detail.ONE) continue;
      StringBuilder b = new StringBuilder("모두 " + found.size() + "개 파일 " + all + "곳\n");
      List<String> rest = new ArrayList<>();
      for (int k = 0; k < found.size(); k++) {
        if (b.length() + blocks.get(k).length() <= limit) b.append(blocks.get(k));
        else rest.add(found.get(k).doc().relative() + " " + hits.get(k).size() + "곳");
      }
      if (d != Detail.ALL) AiCuts.note("검색 " + limit + "자", "「" + asked + "」 " + found.size() + "개 파일 " + all + "곳이 다 들어가지 않아 " + d.label + "만 글로 적고 나머지는 줄 번호로 적음");
      if (!rest.isEmpty()) {
        // 줄을 못 적은 파일도 이름은 알린다. 「글자 @ 파일이름」 으로 그 파일만 다시 찾을 수 있다.
        StringBuilder names = new StringBuilder();
        int told = 0;
        for (String r : rest) {
          if (names.length() + r.length() > REST_FILES) break;
          names.append(told++ == 0 ? "" : ", ").append(r);
        }
        b.append("… 이 글자가 든 파일이 ").append(rest.size()).append("개 더 있다: ").append(names).append(told < rest.size() ? ", …" : "").append("\n  그 파일만 보려면 「검색: 글자 @ 파일이름」 으로 다시 찾는다.\n");
        AiCuts.note("검색 " + limit + "자", "「" + asked + "」 파일 " + rest.size() + "개의 줄을 적지 못함: " + String.join(", ", rest));
      }
      return b.toString();
    }
    throw new IllegalStateException();
  }

  /** 파일 하나에서 찾은 곳들. 같은 줄에서 시작하는 것은 한 번만. */
  private static List<Line> hits(Match m, Pattern p) {
    String text = m.text();
    List<AiMethods.Method> methods = AiMethods.all(text);
    List<int[]> at = new ArrayList<>(m.spans());
    java.util.BitSet seen = new java.util.BitSet();
    for (int[] s : at) seen.set(AiLinks.line(text, s[0]));
    for (Matcher x = p.matcher(text); x.find(); ) {
      int line = AiLinks.line(text, x.start());
      if (seen.get(line)) continue;
      seen.set(line);
      at.add(new int[] {x.start(), Math.max(x.start() + 1, x.end())});
    }
    at.sort(Comparator.comparingInt(s -> s[0]));
    List<Line> out = new ArrayList<>();
    for (int[] s : at) {
      AiMethods.Method in = null;
      for (AiMethods.Method k : methods) if (k.from() <= s[0] && s[0] < k.to() && (in == null || k.to() - k.from() < in.to() - in.from())) in = k;
      int first = AiLinks.line(text, s[0]);
      int last = AiLinks.line(text, Math.min(s[1], text.length()) - 1);
      out.add(new Line(first, last, in == null ? "" : in.name(), shown(text, s[0], s[1], last > first)));
    }
    return out;
  }

  /** 찾은 곳의 글. 여러 줄이면 한 줄로 잇고, 길면 맞은 글자 둘레(여러 줄이면 앞과 뒤)를 보인다. */
  private static String shown(String text, int start, int end, boolean many) {
    int from = text.lastIndexOf('\n', start) + 1;
    int to = text.indexOf('\n', many ? Math.min(end, text.length()) - 1 : start);
    String raw = text.substring(from, to < 0 ? text.length() : to);
    if (many) {
      String one = raw.replaceAll("\\s+", " ").strip();
      return one.length() <= LINE * 2 ? one : one.substring(0, LINE) + " … " + one.substring(one.length() - LINE);
    }
    String line = raw.strip();
    // 긴 줄은 앞에서 자르지 않고 맞은 글자 둘레를 보인다.
    int hit = Math.max(0, start - from - (raw.length() - raw.stripLeading().length()));
    int cut = line.length() <= LINE ? 0 : Math.max(0, Math.min(hit - LINE / 3, line.length() - LINE));
    return line.length() <= LINE ? line : (cut > 0 ? "…" : "") + line.substring(cut, cut + LINE) + (cut + LINE < line.length() ? "…" : "");
  }

  /** 파일 하나의 결과. 글을 적지 않은 곳도 줄 번호와 쿼리 · 메서드 이름은 적는다. 가려진 한 곳이 찾던 곳일 수 있다. */
  private static String block(String path, List<Line> hits, Detail d) {
    StringBuilder b = new StringBuilder(path).append('\n');
    List<String> hidden = new ArrayList<>();
    Set<String> names = new HashSet<>();
    int shown = 0;
    int more = 0;
    for (Line l : hits) {
      String where = l.from() + (l.to() > l.from() ? "~" + l.to() : "") + (l.in().isEmpty() ? "" : " [" + l.in() + "]");
      boolean first = names.add(l.in());
      if (d == Detail.ALL || d == Detail.EACH && (shown < LINES || first && !l.in().isEmpty()) || shown == 0) {
        b.append("  ").append(where).append("  ").append(l.text()).append('\n');
        shown++;
        continue;
      }
      more++;
      if (hidden.size() < HIDDEN) hidden.add(where);
    }
    if (more > 0) b.append("  … 글을 적지 않은 ").append(more).append("곳: ").append(String.join(", ", hidden)).append(more > hidden.size() ? ", …" : "").append('\n');
    return b.toString();
  }

  /** name 이 든 파일의 수. */
  public synchronized int spread(String name) {
    int n = 0;
    for (double d : holding(name).values()) if (d >= 1) n++;
    return n;
  }

  /** at 이 든 메서드 · 쿼리. 없거나 너무 길면 앞뒤 줄. */
  static Hit around(String relative, String text, int at) {
    AiMethods.Method in = null;
    for (AiMethods.Method m : AiMethods.all(text)) if (m.from() <= at && at < m.to() && m.to() - m.from() <= WHOLE && (in == null || m.to() - m.from() > in.to() - in.from())) in = m;
    int line = AiLinks.line(text, at);
    int from = in == null ? Math.max(1, line - AROUND) : AiLinks.line(text, in.from());
    int to = in == null ? line + AROUND : AiLinks.line(text, Math.max(in.from(), in.to() - 1));
    String[] lines = text.split("\r?\n", -1);
    to = Math.min(to, lines.length);
    StringBuilder b = new StringBuilder();
    for (int k = from; k <= to; k++) b.append(lines[k - 1]).append('\n');
    if (in == null) {
      // 통째로 못 보낸 긴 메서드 · 쿼리는 어디서 어디까지인지 알려 나머지를 달라고 할 수 있게 한다.
      AiMethods.Method big = null;
      for (AiMethods.Method m : AiMethods.all(text)) if (m.from() <= at && at < m.to() && (big == null || m.to() - m.from() < big.to() - big.from())) big = m;
      if (big != null) {
        int first = AiLinks.line(text, big.from());
        int last = AiLinks.line(text, Math.max(big.from(), big.to() - 1));
        b.append("(「").append(big.name()).append("」 ").append(first).append('~').append(last).append("줄 가운데 ").append(from).append('~').append(to).append("줄만 보냈다)\n");
        AiCuts.note("긴 메서드 " + WHOLE + "자", relative + " 「" + big.name() + "」 " + first + "~" + last + "줄 가운데 " + from + "~" + to + "줄만 보냄");
      }
    }
    return new Hit(relative, from, to, b.toString());
  }

  /** 루트 기준 경로가 relative 에 맞는 파일들. */
  synchronized List<Path> files(Pattern relative) {
    List<Path> out = new ArrayList<>();
    for (Doc d : docs) if (byPath.get(d.path()) != null && docs.get(byPath.get(d.path())) == d && relative.matcher(d.relative()).find()) out.add(d.path());
    return out;
  }

  /** 파일 이름을 이루는 영문 낱말들(소문자)을 많이 나온 것부터 limit 개. */
  synchronized List<String> vocabulary(int limit) {
    Map<String, Integer> count = new HashMap<>();
    for (Path p : files(CODE_FILE)) {
      for (String part : new HashSet<>(List.of(CAMEL.split(baseName(p).replace('-', '_').replace('.', '_'))))) if (part.length() > 1 && !Character.isDigit(part.charAt(0)) && part.charAt(0) < 128) count.merge(part.toLowerCase(Locale.ROOT), 1, Integer::sum);
    }
    List<String> out = new ArrayList<>(count.keySet());
    out.sort(Comparator.comparing((String w) -> -count.get(w)).thenComparing(Comparator.naturalOrder()));
    return out.size() > limit ? List.copyOf(out.subList(0, limit)) : out;
  }

  private static final Pattern CODE_FILE = Pattern.compile("(?i)\\.(?:java|kt|xml|vue|[jt]sx?|jsp|html?|sql)$");

  synchronized int size() { return docs.size() - dead.size(); }

  /** word 가 든 파일과, 그 파일에 word 의 두 글자 조각이 얼마나 들었는지(0~1). 영문은 이름이나 이름의 한 조각으로 든 것. */
  synchronized Map<Path, Double> holding(String word) {
    Set<String> parts = words(word).keySet();
    Map<Integer, Double> found = new HashMap<>();
    for (String part : parts) if (postings.containsKey(part)) for (int doc : documents(part)) found.merge(doc, 1.0 / parts.size(), Double::sum);
    Map<Path, Double> out = new HashMap<>();
    for (Map.Entry<Integer, Double> e : found.entrySet()) out.put(docs.get(e.getKey()).path(), e.getValue() > 0.999 ? 1 : e.getValue());
    return out;
  }

  private List<Integer> documents(String word) {
    Postings p = postings.get(word);
    List<Integer> out = new ArrayList<>();
    for (int k = 0; k < p.n; k += 2) if (!dead.contains(p.a[k])) out.add(p.a[k]);
    return out;
  }

  /** 파일에서 질문 낱말(idf 무게)이 가장 많이 모인 window 줄 묶음. room(글자)에 맞게 줄을 덜어 낸다. */
  static Hit best(String relative, String text, Map<String, Double> idf, int window, int room) {
    String[] lines = text.split("\r?\n", -1);
    List<Map<String, Integer>> lineWords = new ArrayList<>(lines.length);
    for (String line : lines) lineWords.add(words(line));
    int bestFrom = 0;
    double bestScore = -1;
    for (int from = 0; ; from += STEP) {
      Set<String> hit = new HashSet<>();
      double s = 0;
      for (int k = from; k < Math.min(lines.length, from + window); k++) {
        for (Map.Entry<String, Integer> e : lineWords.get(k).entrySet()) {
          Double v = idf.get(e.getKey());
          if (v == null) continue;
          s += hit.add(e.getKey()) ? v : v * 0.1;
        }
      }
      if (s > bestScore) {
        bestScore = s;
        bestFrom = from;
      }
      if (from + window >= lines.length) break;
    }
    int to = Math.min(lines.length, bestFrom + window);
    StringBuilder b = new StringBuilder();
    int last = bestFrom;
    for (int k = bestFrom; k < to; k++) {
      if (b.length() + lines[k].length() + 1 > room) break;
      b.append(lines[k]).append('\n');
      last = k + 1;
    }
    if (last == bestFrom) return null;
    return new Hit(relative, bestFrom + 1, last, b.toString());
  }

  /** AI 에게 붙일 글: 조각마다 「[찾은 소스: 경로 (줄 a~b)]」 머리. 맞는 것이 없으면 빈 글. */
  public static String format(List<Hit> hits) {
    StringBuilder b = new StringBuilder();
    for (Hit h : hits) {
      b.append("[찾은 소스: ").append(h.path()).append(" (줄 ").append(h.fromLine()).append('~').append(h.toLine()).append(")]\n")
        .append(h.text()).append('\n');
    }
    return b.toString();
  }

  /** 낱말과 나온 횟수(색인 · 질문 같은 규칙). */
  static Map<String, Integer> words(String text) {
    Map<String, Integer> out = new LinkedHashMap<>();
    Matcher m = IDENT.matcher(text);
    while (m.find()) {
      String w = m.group();
      if (w.length() < MIN_WORD || w.length() > MAX_WORD) continue;
      put(out, w.toLowerCase(Locale.ROOT));
      String[] parts = CAMEL.split(w);
      if (parts.length > 1) {
        StringBuilder joined = new StringBuilder();
        for (String p : parts) {
          if (p.isEmpty()) continue;
          joined.append(p);
          if (p.length() >= MIN_WORD) put(out, p.toLowerCase(Locale.ROOT));
        }
        if (w.indexOf('_') >= 0) put(out, joined.toString().toLowerCase(Locale.ROOT));
      }
    }
    Matcher h = HANGUL.matcher(text);
    while (h.find()) {
      String w = h.group();
      for (int k = 0; k + 2 <= w.length(); k++) put(out, w.substring(k, k + 2));
    }
    return out;
  }

  private static void put(Map<String, Integer> out, String w) {
    if (!STOP.contains(w)) out.merge(w, 1, Integer::sum);
  }

  private static String extension(Path file) {
    String n = file.getFileName().toString();
    int dot = n.lastIndexOf('.');
    return dot < 0 ? "" : n.substring(dot + 1).toLowerCase(Locale.ROOT);
  }

  private static String baseName(Path file) {
    String n = file.getFileName().toString();
    int dot = n.indexOf('.');
    return dot < 0 ? n : n.substring(0, dot);
  }
}
