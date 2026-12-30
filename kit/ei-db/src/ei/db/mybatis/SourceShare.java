package ei.db.mybatis;

import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.progress.EmptyProgressIndicator;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import ei.db.ai.AiCuts;
import ei.db.ai.AiLines;
import ei.db.ai.AiNote;
import ei.db.ai.AiParts;
import ei.db.ai.AiSource;
import ei.db.ai.ide.AiSourceService;
import ei.db.DbConfig;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** AI 가 「필요: 이름」 으로 달라고 한 소스 · 테이블을 찾아 이어 보낼 글을 만든다. 작업 스레드에서 부른다. */
public final class SourceShare {
  /** 한 답에 소스를 더 보내는 횟수. 넘으면 있는 것으로 답하게 한다. */
  public static final int ROUNDS = 15;
  /** 한 번에 보내는 글 길이(글자). */
  private static final int LIMIT = 100_000;
  /** 보낼 자리가 이보다 적으면(글자) 더 보내지 않고 있는 것으로 답하게 한다. */
  public static final int LEAST = 2_000;
  /** 머리글 · 잘린 자리 알림이 쓰는 길이(글자). */
  private static final int HEAD = 200;
  /** 「검색:」 낱말 하나로 찾아 보내는 글 길이(글자). */
  private static final int SEARCH = 14_000;
  public static final String ENOUGH = "소스는 여기까지만 보낼 수 있다. 「필요:」 · 「검색:」 을 쓰지 말고 지금까지 받은 것으로 답한다. 확실하지 않은 이름은 지어내지 말고 모른다고 적는다.";

  /** 이어 보낼 자리가 이보다 적으면(글자) 앞에 보낸 소스를 빼고 이만큼 비운다. */
  public static final int LOW = 40_000;
  /** 자리가 LOW 보다 적을 때 붙이는 글. */
  public static final String NOTE = "\n자리가 얼마 남지 않았다. 소스를 더 달라고 하면 앞에 보낸 소스부터 빠진다. 더 달라고 할 때는 지금까지 읽은 것 가운데 답에 쓸 사실을 「메모: 파일이름 줄 번호 사실」 로 한 줄씩 먼저 적는다.\n";

  /** 화면에 남길, 보낸 것 하나. path 는 파일이 아니면(라이브러리 · 테이블) null. */
  public record Sent(String label, @Nullable String path) {}

  /** text 는 AI 에게 이어 보낼 글, sent 는 보낸 것들. */
  public record Shared(String text, List<Sent> sent) {}

  private SourceShare() {}

  /**
   * @param searches 「검색:」 으로 찾아 달라고 한 낱말들
   * @param working 이번에 고친(아직 저장하지 않은) 글들
   * @param near    지금 고치거나 보고 있는 파일들
   * @param removed 사용자가 보내지 않기로 한 경로들
   * @param already 이미 보낸 글들(경로 · 글)과 통째로 보낸 파일들(경로만). 같은 글을 또 보내지 않고, 보낸 것을 더한다
   * @param db      테이블을 읽을 접속. 없으면 null
   * @param scope   이 폴더들 안의 것만 보낸다. 비었으면 모두
   * @param room    이어 보낼 수 있는 글 길이(글자)
   */
  public static Shared share(Project project, List<String> names, List<String> searches, Map<VirtualFile, String> working, Collection<VirtualFile> near, Set<String> removed, Set<String> already, @Nullable DbConfig db, int room, List<Path> scope) {
    return share(project, names, searches, working, near, removed, already, db, room, scope, false);
  }

  /** @param lines 찾은 낱말이 든 메서드 대신, 든 줄을 모두 알려 준다 */
  public static Shared share(Project project, List<String> names, List<String> searches, Map<VirtualFile, String> working, Collection<VirtualFile> near, Set<String> removed, Set<String> already, @Nullable DbConfig db, int room, List<Path> scope, boolean lines) {
    SourceFinder finder = new SourceFinder(project, working, near);
    SourceFinder.Found found = ReadAction.nonBlocking(() -> finder.find(names, removed)).expireWhen(project::isDisposed).executeSynchronously();
    StringBuilder b = new StringBuilder("[보낸 소스] 달라고 한 것을 프로젝트에서 찾았다. " + (lines ? "이 소스가 부르는 것까지 봐야 하면 다시 달라고 하고, 원인을 읽은 줄로 설명할 수 있으면 「원인:」 과 「고칠 곳:」 을 쓴다.\n" : "충분하면 이제 답하고, 이 소스가 부르는 것까지 봐야 알 수 있으면 다시 달라고 한다.\n"));
    List<Sent> sent = new ArrayList<>();
    List<String> notes = new ArrayList<>(found.notes());
    List<SourceFinder.Source> in = new ArrayList<>();
    for (SourceFinder.Source s : found.sources()) {
      if (s.file() == null || inside(s.file().toNioPath(), scope)) in.add(s);
      else notes.add(s.name() + ": 사용자가 보라고 한 소스 밖에 있다(" + s.label() + "). 없이 답한다.");
    }
    sources(b, in, sent, notes, already, Math.min(LIMIT, room));
    for (String name : found.missing()) {
      String table = name.substring(name.lastIndexOf('.') + 1);
      NewTables t = db == null ? NewTables.NONE : NewTables.read(project, new EmptyProgressIndicator(), db, table, List.of());
      if (t.names().isEmpty() && name.contains(".")) t = db == null ? NewTables.NONE : NewTables.read(project, new EmptyProgressIndicator(), db, name.substring(0, name.lastIndexOf('.')), List.of());
      if (t.names().isEmpty()) notes.add(ReadAction.nonBlocking(() -> finder.missing(name)).expireWhen(project::isDisposed).executeSynchronously());
      else {
        b.append(t.schema()).append('\n');
        for (String n : t.names()) sent.add(new Sent(n, null));
      }
    }
    AiSource source = AiSourceService.get(project).source();
    for (String word : searches) {
      int left = Math.min(SEARCH, room - b.length());
      if (lines) {
        String where = left < LEAST ? "" : source.lines(word, left, scope);
        if (where.isEmpty()) {
          String other = left < LEAST ? "" : source.elsewhere(word, scope);
          notes.add("검색 「" + word + "」: " + (left < LEAST ? "이번 차례에는 보낼 자리가 없다. 필요하면 다음 차례에 다시 찾는다." : other.isEmpty() ? "그 글자가 든 파일이 없다." : other));
        }
        else {
          b.append(searched(word)).append(where).append('\n');
          sent.add(new Sent("검색 「" + word + "」", null));
        }
        continue;
      }
      Set<String> skip = new HashSet<>(already);
      skip.addAll(removed);
      List<AiSource.Hit> hits = left < LEAST ? List.of() : source.grep(word, left, scope, skip);
      if (hits.isEmpty()) {
        notes.add("검색 「" + word + "」: " + (left < LEAST ? "이번 차례에는 보낼 자리가 없다. 필요하면 다음 차례에 다시 찾는다." : "아직 보내지 않은 파일에는 그 글자가 없다."));
        continue;
      }
      b.append(searched(word)).append(AiSource.format(hits));
      for (AiSource.Hit h : hits) sent.add(new Sent(h.path() + " (" + h.fromLine() + "~" + h.toLine() + ")", h.path()));
      List<String> rest = source.skipped();
      if (!rest.isEmpty()) notes.add("검색 「" + word + "」: 이 밖에 " + rest.size() + "곳에 더 있다. " + String.join(", ", rest.subList(0, Math.min(rest.size(), MORE_PLACES))) + (rest.size() > MORE_PLACES ? ", …" : "") + " 볼 곳은 「필요: 파일이름 줄~줄」 로 읽는다.");
    }
    if (!notes.isEmpty()) b.append("[알림]\n- ").append(String.join("\n- ", notes)).append('\n');
    return new Shared(b.toString(), sent);
  }

  /** 검색 결과의 머리 줄. */
  public static String searched(String word) { return "[검색: " + word + "]\n"; }

  /** names 가운데 프로젝트에 있는데 아직 보내지 않은 파일들. 자리가 모자라면 asked 의 메서드만. 없으면 sent 가 비었다. */
  public static Shared unsent(Project project, List<String> names, Set<String> asked, Collection<VirtualFile> near, Set<String> already, int room, List<Path> scope) {
    List<SourceFinder.Source> found = new ArrayList<>();
    for (SourceFinder.Source s : mentioned(project, names, Map.of(), near, Set.of(), null)) {
      if (inside(s.file().toNioPath(), scope) && already.stream().noneMatch(a -> a.equals(s.label()) || a.startsWith(s.label() + "\0"))) found.add(s.with(asked));
    }
    StringBuilder b = new StringBuilder("[보낸 소스] 프로젝트에서 더 찾은 소스다.\n");
    List<Sent> sent = new ArrayList<>();
    sources(b, found, sent, new ArrayList<>(), already, Math.min(LIMIT, room));
    return new Shared(b.toString(), sent);
  }

  /** names 가 말한 파일들을 자리를 고르게 나눠 보낸다. 자리보다 큰 파일은 asked(소문자)의 메서드 · 쿼리만. */
  public static Shared places(Project project, List<String> names, Set<String> asked, Collection<VirtualFile> near, Set<String> already, int room, List<Path> scope) {
    Map<String, SourceFinder.Source> found = new LinkedHashMap<>();
    for (SourceFinder.Source s : mentioned(project, names, Map.of(), near, Set.of(), null)) if (inside(s.file().toNioPath(), scope)) found.putIfAbsent(s.label(), s.with(asked));
    List<SourceFinder.Source> small = new ArrayList<>(found.values());
    small.sort(Comparator.comparingInt(s -> s.text().length()));
    StringBuilder b = new StringBuilder();
    List<Sent> sent = new ArrayList<>();
    for (int k = 0; k < small.size() && room - b.length() >= LEAST; k++) sources(b, List.of(small.get(k)), sent, new ArrayList<>(), already, Math.min(LIMIT, (room - b.length()) / (small.size() - k)));
    return new Shared(b.toString(), sent);
  }

  /** 후보 하나에서 보내는 길이(글자)와, 그 파일에 무엇이 더 있는지 적는 길이. */
  /** 조각으로 못 보낸 곳 가운데 자리를 알리는 수. */
  private static final int MORE_PLACES = 30;
  private static final int CANDIDATE = 12_000;
  private static final int CANDIDATE_MAP = 400;

  /** 후보들에서 질문에 맞은 메서드 · 쿼리만 앞에서부터 자리만큼 보낸다. done 에는 보냈거나 읽지 못한 후보를 더한다. */
  public static Shared candidates(Project project, List<AiNote.Candidate> all, List<AiNote.Candidate> done, Set<String> already, int room, List<Path> scope) {
    AiSource source = AiSourceService.get(project).source();
    StringBuilder b = new StringBuilder();
    List<Sent> sent = new ArrayList<>();
    for (AiNote.Candidate c : all) {
      int left = Math.min(CANDIDATE, room - b.length() - HEAD - CANDIDATE_MAP);
      if (left < LEAST) {
        AiCuts.note("후보 소스 자리 " + room + "자", "자리가 모자라 후보 " + (all.size() - all.indexOf(c)) + "개를 이번 차례에 보내지 않음: " + c.path() + " 부터");
        break;
      }
      done.add(c);
      Path file = source.file(c.path());
      if (file == null || !inside(file, scope)) continue;
      String text;
      try {
        text = AiSource.read(file);
      }
      catch (IOException e) {
        // 색인한 뒤 지워진 파일.
        continue;
      }
      Set<String> asked = new HashSet<>();
      for (String m : c.members()) asked.add(m.toLowerCase(Locale.ROOT));
      String label = SourceFinder.path(project, file.toString().replace('\\', '/'));
      String some = asked.isEmpty() ? text.length() <= left ? text : null : AiParts.pick(text, asked, left);
      if (some == null) some = AiLines.slice(text, new AiLines.Range(1, Integer.MAX_VALUE), label, left / 2);
      if (some.length() < text.length()) {
        some = some.stripTrailing() + "\n" + AiLines.map(text, label, CANDIDATE_MAP);
        AiCuts.note("후보 소스 " + CANDIDATE + "자", label + " " + text.length() + "자 가운데 " + (asked.isEmpty() ? "앞부분" : "맞은 쿼리 · 메서드 " + asked) + " 만 보냄");
      }
      if (!already.add(label + "\0" + some)) continue;
      b.append("── ").append(label).append(" ──\n").append(some.stripTrailing()).append("\n\n");
      sent.add(new Sent(label, label));
    }
    return new Shared(b.toString(), sent);
  }

  /** scope 의 폴더들 안에 있는가. scope 가 비었거나 파일이 아니면 그렇다. */
  public static boolean inside(@Nullable Path file, List<Path> scope) { return scope.isEmpty() || file == null || scope.stream().anyMatch(file::startsWith); }

  /** 소스들을 limit 글자 안에서 적고 보낸 것을 sent · already 에 더한다. */
  static void sources(StringBuilder b, List<SourceFinder.Source> sources, List<Sent> sent, List<String> notes, Set<String> already, int limit) {
    int left = limit;
    for (SourceFinder.Source s : sources) {
      String label = s.lines() == null ? s.label() : s.label() + " (" + s.lines() + "줄)";
      if (already.contains(s.label()) || already.contains(s.label() + "\0" + s.text()) || already.contains(label)) {
        notes.add(s.name() + ": 이미 보냈다. 위에서 찾아 쓴다.");
        continue;
      }
      // 통째로 못 보내면 물어본 메서드 · 쿼리만.
      String text;
      if (left < LEAST) text = s.lines() == null && s.text().length() <= left ? s.text() : null;
      else if (s.lines() != null) text = AiLines.slice(s.text(), s.lines(), s.label(), left - HEAD);
      else if (s.text().length() <= left) text = s.text();
      else {
        text = AiParts.pick(s.text(), s.asked(), left - AiParts.MAP - HEAD);
        // 물어본 메서드가 없으면 앞부분을 보내고, 나머지는 AI 가 줄을 골라 달라고 한다. 다른 파일의 자리는 남긴다.
        if (text == null) text = AiLines.slice(s.text(), new AiLines.Range(1, Integer.MAX_VALUE), s.label(), (left - AiParts.MAP - HEAD) / 2);
        text = text.stripTrailing() + "\n" + AiLines.map(s.text(), s.label(), AiParts.MAP);
      }
      if (text == null) {
        notes.add(s.name() + ": 한 번에 보낼 수 있는 길이를 넘어 빠졌다. 필요하면 메서드 이름까지 적어 다시 달라고 한다.");
        continue;
      }
      if (!already.add(s.label() + "\0" + text)) {
        notes.add(s.name() + ": 이미 보냈다. 위에서 찾아 쓴다.");
        continue;
      }
      if (s.lines() != null) already.add(label);
      left -= text.length();
      b.append("── ").append(s.label()).append(" ──\n").append(text.stripTrailing()).append("\n\n");
      Sent one = new Sent(label, s.file() == null ? null : s.label());
      if (!sent.contains(one)) sent.add(one);
    }
  }

  /** 이름이 확실한 것만: 수정 내용에 적힌 다른 파일 · 클래스.메서드. 못 찾은 것은 조용히 넘긴다. */
  static List<SourceFinder.Source> mentioned(Project project, List<String> names, Map<VirtualFile, String> working, Collection<VirtualFile> near, Set<String> removed, @Nullable VirtualFile except) {
    SourceFinder.Found found = ReadAction.nonBlocking(() -> new SourceFinder(project, new HashMap<>(working), near).find(names, removed)).expireWhen(project::isDisposed).executeSynchronously();
    List<SourceFinder.Source> out = new ArrayList<>();
    for (SourceFinder.Source s : found.sources()) if (s.file() != null && !s.file().equals(except)) out.add(s);
    return out;
  }
}
