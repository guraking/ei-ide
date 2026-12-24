package local.bootservers.filebench;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;

/**
 * 예제를 미리 돌린 결과(jar 안 results.json, IntelliJ 클래스 없음). kit/boot-servers/filebench-verify 가 예제를 실제로 돌려 만든다.
 * SFTP · DB 예제는 테스트 서버에서 돌린 결과라 작업대에서 실행하지 않아도 무엇이 나오는지 보인다.
 */
public final class FileResults {

    static final String FILE = "/filebench/results.json";
    private static final Gson GSON = new GsonBuilder().disableHtmlEscaping().setPrettyPrinting().create();

    /** hash 는 돌릴 때의 예제 내용. 예제를 고치고 다시 돌리지 않으면 점검이 막는다. */
    public record Saved(String hash, String text, List<FileBench.OutFile> files) {
    }

    private FileResults() {
    }

    static String key(FileExamples.Example e) {
        return e.group() + " / " + e.title();
    }

    static String hash(FileExamples.Example e) {
        try {
            String all = e.dependencies() + "\n" + e.needs() + "\n" + e.java() + "\n" + e.members() + "\n" + e.usage() + "\n" + e.setup() + "\n" + samples(e);
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(all.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest, 0, 6);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }

    private static String samples(FileExamples.Example e) {
        StringBuilder out = new StringBuilder();
        for (FileExamples.Sample s : e.samples()) {
            out.append(s).append('\n').append(s.text());
        }
        return out.toString();
    }

    public static Map<String, Saved> load() throws IOException {
        Map<String, Saved> out = parse(FileExamples.resource(FILE));
        if (out == null) {
            throw new IOException(FILE + " 이 비었습니다.");
        }
        return out;
    }

    static Map<String, Saved> parse(String json) {
        return GSON.fromJson(json, new TypeToken<Map<String, Saved>>() {
        }.getType());
    }

    static String write(Map<String, Saved> all) {
        return GSON.toJson(all) + "\n";
    }
}
