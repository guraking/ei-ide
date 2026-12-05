package local.moacomplete;

import com.intellij.openapi.editor.Document;
import com.intellij.openapi.fileEditor.FileDocumentManager;
import com.intellij.openapi.fileEditor.FileEditorManager;
import com.intellij.openapi.project.DumbService;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.roots.ProjectFileIndex;
import com.intellij.openapi.vfs.VfsUtilCore;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiFile;
import com.intellij.psi.search.FilenameIndex;
import com.intellij.psi.search.GlobalSearchScope;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 인라인 완성 한 번: 읽기 동작 안에서 프롬프트를 만들고({@link #prepare}), 뒤쪽 스레드에서 계산기에 묻는다({@link #complete}).
 * MoaInlineProvider(Kotlin)가 부른다.
 */
public final class MoaComplete {
    /** 한 줄로 물을 때 최대 토큰. 한 줄은 보통 10~20 토큰이다. */
    static final int LINE_TOKENS = 48;
    /** 여러 줄로 물을 때 최대 줄 수 · 토큰. */
    static final int MULTILINE_LINES = 8;
    static final int MULTILINE_TOKENS = 160;
    /** 계산기 답을 기다리는 최대 시간. 처음 파일을 읽을 때(캐시 없음) 몇 초 걸린다. */
    static final long TIMEOUT_MS = 30_000;
    /** 이보다 큰 파일은 다른 파일 문맥으로 넣지 않는다(머리만 쓰지만 읽기부터 아낀다). */
    private static final long CONTEXT_FILE_MAX_BYTES = 512 * 1024;
    /** 열린 탭에서 넣는 다른 파일 최대 수. */
    private static final int OPEN_TAB_FILES = 2;

    private MoaComplete() {
    }

    /** 계산기에 보낼 것 한 묶음. */
    public record Input(Prompt.Built built) {
    }

    /** 이 사건에 우리가 나설지. 타자(DocumentChange)는 「저절로 보이기」가 켜져 있을 때만, 부르기(DirectCall)는 언제나. */
    public static boolean accepts(boolean typing, boolean directCall) {
        Settings.Values v = Settings.values();
        if (!v.enabled || !(directCall || typing && v.auto)) {
            return false;
        }
        return Engine.get().state() != Engine.State.UNAVAILABLE;
    }

    public static int delayMs() {
        return Settings.delayMs();
    }

    /** 읽기 동작 안에서 부른다. 이 파일 종류가 꺼져 있거나 파일이 아니면 null. */
    public static @Nullable Input prepare(PsiFile psiFile, Document document, int offset) {
        VirtualFile file = FileDocumentManager.getInstance().getFile(document);
        if (file == null || !file.isInLocalFileSystem() || !Settings.kindOn(Settings.Kind.of(file.getExtension()))) {
            return null;
        }
        Project project = psiFile.getProject();
        String text = document.getImmutableCharSequence().toString();
        if (offset < 0 || offset > text.length()) {
            return null;
        }
        List<Prompt.ContextFile> context = context(project, file, text);
        Prompt.Built built = Prompt.build(project.getName(), relativePath(project, file), text, offset, context, Settings.values().multiline);
        return new Input(built);
    }

    /** 뒤쪽 스레드에서 부른다. 넣을 글(없으면 빈 글). 끊기면 InterruptedException. */
    public static String complete(Input input) throws InterruptedException {
        Prompt.Built built = input.built();
        String raw = built.multiline()
                ? Engine.get().complete(built.prompt(), MULTILINE_TOKENS, MULTILINE_LINES, TIMEOUT_MS)
                : Engine.get().complete(built.prompt(), LINE_TOKENS, 1, TIMEOUT_MS);
        return Prompt.tidy(raw, built);
    }

    private static String relativePath(Project project, VirtualFile file) {
        VirtualFile root = ProjectFileIndex.getInstance(project).getContentRootForFile(file);
        String rel = root == null ? null : VfsUtilCore.getRelativePath(file, root, '/');
        if (rel == null) {
            return file.getName();
        }
        // 워크스페이스에 저장소가 여럿이면 저장소(내용 루트) 이름을 앞에 둔다.
        return root.getName() + "/" + rel;
    }

    /** 짝 파일(매퍼 · import 클래스)을 먼저, 그다음 같은 종류의 열린 탭. 같은 파일은 한 번만. */
    private static List<Prompt.ContextFile> context(Project project, VirtualFile current, String text) {
        Set<VirtualFile> files = new LinkedHashSet<>();
        if (!DumbService.isDumb(project)) {
            GlobalSearchScope scope = GlobalSearchScope.projectScope(project);
            for (String tail : Related.candidates(current.getName(), text)) {
                Collection<VirtualFile> found = FilenameIndex.getVirtualFilesByName(Related.fileName(tail), scope);
                // 경로 꼬리가 있는 후보(클래스)는 패키지 경로가 맞는 것, 이름만 있는 후보(매퍼 XML)는 처음 찾은 것.
                for (VirtualFile f : found) {
                    if (!f.equals(current) && (tail.indexOf('/') < 0 || f.getPath().endsWith("/" + tail))) {
                        files.add(f);
                        break;
                    }
                }
            }
        }
        Settings.Kind kind = Settings.Kind.of(current.getExtension());
        int tabs = 0;
        for (VirtualFile f : FileEditorManager.getInstance(project).getOpenFiles()) {
            if (tabs >= OPEN_TAB_FILES) {
                break;
            }
            if (!f.equals(current) && f.isInLocalFileSystem() && Settings.Kind.of(f.getExtension()) == kind && files.add(f)) {
                tabs++;
            }
        }
        List<Prompt.ContextFile> out = new ArrayList<>();
        for (VirtualFile f : files) {
            if (f.isDirectory() || f.getLength() > CONTEXT_FILE_MAX_BYTES || f.getFileType().isBinary()) {
                continue;
            }
            Document doc = FileDocumentManager.getInstance().getDocument(f);
            if (doc != null) {
                out.add(new Prompt.ContextFile(relativePath(project, f), doc.getImmutableCharSequence().toString()));
            }
        }
        return out;
    }
}
