package local.bootservers.example;

import com.intellij.openapi.project.Project;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.util.List;
import java.util.Set;
import java.util.function.Function;

/**
 * 「예제 찾기」 창에 예제를 내놓는 한 갈래(JavaScript · 람다 · CSS …). 창은 모든 갈래를 같은 모양으로 보인다:
 * 코드 탭, 고르기(Vue · React 처럼 같은 예제의 다른 모양), 결과 탭, 실행.
 */
public abstract class ExampleSource {

    /** section 은 그룹 위 묶음(없으면 빈 문자열). text 는 제목 · 설명 말고 찾기에 쓰는 글, data 는 갈래마다의 예제. */
    public record Item(String section, String group, String title, String description, String text, Object data) {
    }

    /** 코드 탭 하나. extension 으로 색을 정한다. */
    public record Pane(String name, String extension, String text) {
    }

    /** note 는 설명 아래 한 줄(없으면 빈 문자열), status 는 상태 줄 글. */
    public record Page(List<Pane> panes, String note, List<Result> results, String status) {
    }

    public sealed interface Result permits Text, Table, Picture {
    }

    public record Text(String name, String text) implements Result {
    }

    /** errors 는 빨간 글로 보일 줄 번호(0부터), note 는 테이블 아래 한 줄. */
    public record Table(String name, List<String> columns, List<List<String>> rows, Set<Integer> errors, String note) implements Result {
    }

    /** jar 안 그림 경로. */
    public record Picture(String resource) implements Result {
    }

    /** 첫 코드 탭에서 밑줄 그을 자리. */
    public record Mark(int offset, int length) {
    }

    /** selected 는 먼저 보일 결과의 순번. */
    public record Done(List<Result> results, int selected, String status, boolean failed, List<Mark> marks) {
    }

    /** 실행 하나. run() 은 풀 스레드에서, stop() 은 다른 스레드에서 부른다. */
    public interface Job {
        Done run() throws IOException;

        void stop();
    }

    /** 코드 탭 글들로 만든 글을 복사하는 링크. */
    public record CopyLink(String name, Function<List<String>, String> text, String copied) {
    }

    /** 도구가 바꾼 결과. texts 는 코드 탭마다 새 글, output 은 결과에 보일 글(없으면 null), run 이면 이어서 실행한다. */
    public record Changed(List<String> texts, @Nullable String output, boolean run, String status) {
    }

    /** 코드 탭 글을 바꾸는 도구. apply 는 EDT 에서 부르고, 사용자가 취소했으면 null 을 준다. ai 면 이 PC 에 AI 가 있을 때만 보인다. */
    public record Tool(String name, boolean ai, Apply apply) {
        public interface Apply {
            @Nullable Changed apply(Project project, List<String> picks, List<String> texts);
        }
    }

    /** 실행 · 도구를 시작하지 못한 이유. fixName 이 있으면 누를 링크를 같이 보인다. */
    public static final class Problem extends RuntimeException {
        final @Nullable String fixName;
        final @Nullable Runnable fix;

        public Problem(String message) {
            this(message, null, null);
        }

        public Problem(String message, @Nullable String fixName, @Nullable Runnable fix) {
            super(message);
            this.fixName = fixName;
            this.fix = fix;
        }
    }

    /** 설정을 기억하는 이름. */
    public abstract String id();

    /** 트리 맨 위에 보이는 이름. */
    public abstract String name();

    public abstract List<Item> load() throws IOException;

    /** 고르기 줄. 한 줄에서 하나씩 고르고, 고른 이름이 picks 로 온다. */
    public List<List<String>> options(Item item) {
        return List.of();
    }

    public abstract Page page(Item item, List<String> picks) throws IOException;

    public boolean runnable(Item item) {
        return false;
    }

    /** 예제를 고르면 바로 실행할지(적어 둔 결과가 없는 갈래). */
    public boolean autoRun(Item item) {
        return false;
    }

    /** EDT 에서 부른다. 시작하지 못하면 Problem. */
    public Job job(Project project, Item item, List<String> picks, List<String> texts) {
        throw new UnsupportedOperationException();
    }

    public List<CopyLink> copyLinks(Item item, List<String> picks) {
        return List.of();
    }

    public List<Tool> tools() {
        return List.of();
    }}
