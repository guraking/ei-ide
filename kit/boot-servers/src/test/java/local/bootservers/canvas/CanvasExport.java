package local.bootservers.canvas;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/** 모든 예제를 HTML · Vue · React · JavaScript 파일로 내보낸다. canvasbench-verify 가 실제 브라우저에서 돌릴 때 쓴다. 인자: 내보낼 폴더. */
public final class CanvasExport {

    public static void main(String[] args) throws IOException {
        Path dir = Path.of(args[0]);
        Files.createDirectories(dir);
        List<CanvasExamples.Example> all = CanvasExamples.load();
        StringBuilder list = new StringBuilder();
        for (int i = 0; i < all.size(); i++) {
            CanvasExamples.Example e = all.get(i);
            String name = "%03d".formatted(i);
            Files.writeString(dir.resolve(name + ".js"), e.code());
            Files.writeString(dir.resolve(name + ".html"), CanvasExamples.html(e.title(), e.code()));
            Files.writeString(dir.resolve(name + ".vue"), CanvasExamples.vue(e.code()));
            Files.writeString(dir.resolve(name + ".jsx"), CanvasExamples.react(e.code()));
            list.append(name).append('\t').append(e.group()).append('\t').append(e.title());
            for (CanvasExamples.Knob k : e.knobs()) {
                list.append('\t').append(k.key()).append(' ').append(k.isRange() ? k.min() + " " + k.max() : "text");
            }
            list.append('\n');
        }
        Files.writeString(dir.resolve("list.tsv"), list);
        Files.writeString(dir.resolve("hash.txt"), CanvasExamples.fingerprint(all) + "\n");
        System.out.println(all.size() + "개");
    }
}
