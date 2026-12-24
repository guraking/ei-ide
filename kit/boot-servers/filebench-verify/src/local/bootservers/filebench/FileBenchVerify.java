package local.bootservers.filebench;

import local.bootservers.lambda.LambdaBench;

import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/**
 * 파일 처리 작업대 예제를 실제로 돌린다. 인자: 자바 판(8 · 17) 예제 폴더 results.json 쓰기(true · false) 예제 파일 이름...
 * 라이브러리는 CLASSPATH 환경값으로 받는다(실행기가 띄우는 java 가 그대로 물려받는다). run.sh 가 부른다.
 * 쓰기가 false 면 저장된 결과와 견줘 다른 예제를 알린다.
 */
public final class FileBenchVerify {

    private static final int WORKERS = Math.max(2, Runtime.getRuntime().availableProcessors());

    /** 서버 예제가 conf/ 에서 읽는 것. 돌릴 때마다 다른 키라서 결과에는 담지 않는다. */
    private static final Path SERVER_DIR = Path.of("/var/tmp/filebench-servers");
    private static final List<String> SERVER_FILES = List.of("known_hosts", "batch_key", "ftp.crt");
    private static final String CONF = "conf/";

    /** 서버 예제는 스레드 하나로만 돌아 한 번에 하나만 잡는다. */
    private static FileLock lock;

    private FileBenchVerify() {
    }

    public static void main(String[] args) throws Exception {
        int release = Integer.parseInt(args[0]);
        Path dir = Path.of(args[1]);
        Path json = dir.resolve("results.json");
        boolean write = Boolean.parseBoolean(args[2]);
        boolean show = Boolean.getBoolean("moa.show");
        String only = System.getProperty("moa.only", "");
        List<FileExamples.Example> all = new ArrayList<>();
        for (int i = 3; i < args.length; i++) {
            try {
                all.addAll(FileExamples.parse(Files.readString(dir.resolve(args[i] + ".txt"))));
            } catch (IllegalArgumentException e) {
                System.out.println("모양 틀림 " + args[i] + ".txt " + e.getMessage());
                System.exit(1);
            }
        }
        List<FileExamples.Example> examples = new ArrayList<>();
        for (FileExamples.Example e : all) {
            if (e.java() == release && e.title().contains(only)) {
                examples.add(e);
            }
        }
        if (examples.isEmpty()) {
            return;
        }
        List<String> errors = FileCompile.errors(examples, release, System.getenv("CLASSPATH"));
        if (!errors.isEmpty()) {
            System.out.println(String.join("\n", errors));
            System.out.println("컴파일 오류 " + errors.size() + "건 (Java " + release + ")");
            System.exit(1);
        }
        Path java = LambdaBench.javaIn(Path.of(System.getProperty("java.home")), false);
        ExecutorService many = Executors.newFixedThreadPool(WORKERS);
        ExecutorService one = Executors.newSingleThreadExecutor();
        Map<FileExamples.Example, Future<FileBench.Output>> runs = new LinkedHashMap<>();
        for (FileExamples.Example e : examples) {
            // 서버 예제는 같은 서버 폴더를 쓰므로 하나씩
            boolean server = e.needs().contains("서버");
            runs.put(e, (server ? one : many).submit(() -> {
                List<FileExamples.Sample> samples = new ArrayList<>(e.samples());
                if (server) {
                    // 다른 창에서 동시에 돌려도 계정 폴더를 한 예제씩만 쓰게 한다. 잠금은 이 예제가 끝날 때 푼다
                    lock = FileChannel.open(SERVER_DIR.resolve("lock"), StandardOpenOption.CREATE, StandardOpenOption.WRITE).lock();
                    if (new ProcessBuilder(System.getProperty("moa.servers"), "reset").inheritIO().start().waitFor() != 0) {
                        throw new IllegalStateException("servers.sh reset 이 실패했습니다. servers.sh start 를 먼저 하세요.");
                    }
                    for (String name : SERVER_FILES) {
                        samples.add(new FileExamples.Sample(CONF + name, "UTF-8", false, Files.readString(SERVER_DIR.resolve(name))));
                    }
                }
                String setup = FileCompile.prelude(e, false) + e.setup();
                try {
                    return FileBench.run(new LambdaBench.Run(), java, e.members(), FileCompile.prelude(e, true) + e.usage(), samples, setup);
                } finally {
                    if (server) {
                        lock.acquiredBy().close();
                    }
                }
            }));
        }
        Map<String, FileResults.Saved> saved = Files.exists(json) ? FileResults.parse(Files.readString(json)) : new LinkedHashMap<>();
        int bad = 0;
        for (Map.Entry<FileExamples.Example, Future<FileBench.Output>> r : runs.entrySet()) {
            FileExamples.Example e = r.getKey();
            FileBench.Output o = r.getValue().get();
            String key = FileResults.key(e);
            if (o.result().failed()) {
                bad++;
                System.out.println("실패 " + key + (o.result().timedOut() ? " (시간 초과)" : "") + "\n" + o.text());
                continue;
            }
            List<FileBench.OutFile> files = new ArrayList<>(o.files());
            if (e.needs().contains("서버")) {
                files.removeIf(f -> f.path().startsWith(CONF));
            }
            FileResults.Saved now = new FileResults.Saved(FileResults.hash(e), o.text(), files);
            if (show) {
                System.out.println("== " + key + "\n" + now.text());
                for (FileBench.OutFile f : now.files()) {
                    System.out.println("  [" + f + "]\n    " + f.text().stripTrailing().replace("\n", "\n    "));
                }
            }
            if (now.text().isBlank()) {
                bad++;
                System.out.println("출력 없음 " + key);
            }
            if (!write && saved.containsKey(key) && saved.get(key).hash().equals(now.hash()) && !saved.get(key).equals(now)) {
                bad++;
                System.out.println("결과가 돌릴 때마다 다름 " + key + "\n--- 저장\n" + saved.get(key) + "\n--- 지금\n" + now);
            }
            saved.put(key, now);
        }
        many.shutdown();
        one.shutdown();
        if (write && bad == 0) {
            Map<String, FileResults.Saved> out = new LinkedHashMap<>();
            for (String file : FileExamples.FILES) {
                if (Files.exists(dir.resolve(file + ".txt"))) {
                    for (FileExamples.Example e : FileExamples.parse(Files.readString(dir.resolve(file + ".txt")))) {
                        FileResults.Saved s = saved.get(FileResults.key(e));
                        if (s != null) {
                            out.put(FileResults.key(e), s);
                        }
                    }
                }
            }
            Files.writeString(json, FileResults.write(out), StandardCharsets.UTF_8);
        }
        System.out.println("Java " + release + ": " + examples.size() + "개 중 문제 " + bad + "개");
        System.exit(bad == 0 ? 0 : 1);
    }
}
