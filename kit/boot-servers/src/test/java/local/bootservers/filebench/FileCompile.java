package local.bootservers.filebench;

import javax.tools.Diagnostic;
import javax.tools.DiagnosticCollector;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.SimpleJavaFileObject;
import javax.tools.StandardJavaFileManager;
import javax.tools.ToolProvider;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

/** 예제를 붙여 넣은 그대로(예제에 적힌 import 만으로, 예제의 Java 판 문법으로) 컴파일한다. 점검과 filebench-verify 가 같이 쓴다. */
final class FileCompile {

    static final String CLASS_NAME = "MoaLambda";
    private static final String SETUP_IMPORTS = "import java.io.*;\nimport java.math.*;\nimport java.nio.charset.*;\nimport java.nio.file.*;\n"
            + "import java.time.*;\nimport java.util.*;\n";
    private static final String DB = "DB";
    private static final String BATCH = "spring-batch";

    private record Source(FileExamples.Example example, String name, String text) {
    }

    private FileCompile() {
    }

    /** DB · Spring Batch 예제가 스프링에서 받는 변수. 예제 코드 앞에 붙인다. */
    static String prelude(FileExamples.Example e, boolean usage) {
        StringBuilder out = new StringBuilder();
        boolean batch = String.join(" ", e.dependencies()).contains(BATCH);
        if (e.needs().contains(DB) || batch) {
            out.append("javax.sql.DataSource dataSource = moa.Support.dataSource(); org.springframework.jdbc.core.JdbcTemplate jdbcTemplate ="
                    + " new org.springframework.jdbc.core.JdbcTemplate(dataSource); ");
        }
        if (e.needs().contains(DB) && usage) {
            out.append("org.apache.ibatis.session.SqlSessionFactory sqlSessionFactory = moa.Support.sqlSessionFactory(MoaLambda.class); ");
        }
        if (batch && usage) {
            out.append("moa.BatchRun moaBatch = moa.BatchRun.start(MoaLambda.class); org.springframework.context.ApplicationContext context = moaBatch.context();"
                    + " org.springframework.batch.core.launch.JobLauncher jobLauncher = moaBatch.jobLauncher(); org.springframework.batch.core.Job job = moaBatch.job(); ");
        }
        return out.toString();
    }

    /** 컴파일 오류 글(예제 제목 · 줄 · 메시지). 모두 되면 빈 목록. classpath 는 라이브러리 jar 들, 없으면 빈 문자열. */
    static List<String> errors(List<FileExamples.Example> examples, int release, String classpath) throws IOException {
        List<Source> sources = new ArrayList<>();
        for (int i = 0; i < examples.size(); i++) {
            FileExamples.Example e = examples.get(i);
            FileBench.Members m = FileBench.members(e.members());
            String pack = "p" + i;
            sources.add(new Source(e, pack + "/" + CLASS_NAME, "package " + pack + "; " + String.join(" ", m.imports()) + " public class " + CLASS_NAME
                    + " {\n" + m.body() + "\nstatic void moaUse() throws Exception { " + prelude(e, true) + "\n" + e.usage() + "\n}\n}\n"));
            if (!e.setup().isEmpty()) {
                sources.add(new Source(e, pack + "/MoaSetup", "package " + pack + ";\n" + SETUP_IMPORTS + "class MoaSetup { static void moaSetup() throws Exception { "
                        + prelude(e, false) + "\n" + e.setup() + "\n}\n}\n"));
            }
        }
        JavaCompiler javac = ToolProvider.getSystemJavaCompiler();
        DiagnosticCollector<JavaFileObject> found = new DiagnosticCollector<>();
        Path out = Files.createTempDirectory("moa-filebench-check");
        List<String> errors = new ArrayList<>();
        try (StandardJavaFileManager files = javac.getStandardFileManager(found, null, null)) {
            List<JavaFileObject> units = new ArrayList<>();
            for (Source s : sources) {
                units.add(new SimpleJavaFileObject(URI.create("string:///" + s.name() + ".java"), JavaFileObject.Kind.SOURCE) {
                    @Override
                    public CharSequence getCharContent(boolean ignore) {
                        return s.text();
                    }
                });
            }
            List<String> options = List.of("--release", String.valueOf(release), "-proc:none", "-Xlint:-options", "-Xmaxerrs", "1000",
                    "-classpath", classpath.isEmpty() ? out.toString() : classpath, "-d", out.toString());
            boolean ok = javac.getTask(null, files, found, options, null, units).call();
            for (Diagnostic<? extends JavaFileObject> d : found.getDiagnostics()) {
                if (d.getKind() != Diagnostic.Kind.ERROR) {
                    continue;
                }
                String at = d.getSource() == null ? "" : d.getSource().toUri().toString();
                String line = d.getMessage(null);
                for (Source s : sources) {
                    if (at.endsWith("/" + s.name() + ".java")) {
                        line = FileResults.key(s.example()) + ": " + line + "\n    " + s.text().split("\n", -1)[(int) d.getLineNumber() - 1];
                    }
                }
                errors.add(line);
            }
            if (!ok && errors.isEmpty()) {
                errors.add("컴파일하지 못했습니다(메시지 없음).");
            }
        } finally {
            try (Stream<Path> walk = Files.walk(out)) {
                for (Path p : walk.sorted(Comparator.reverseOrder()).toList()) {
                    Files.delete(p);
                }
            }
        }
        return errors;
    }
}
