package local.bootservers.jsp;

import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/** JSP 파일이 놓인 웹 뿌리 폴더(WEB-INF 를 품은 폴더)와 그 안의 경로 찾기. */
final class JspWeb {

    static final String WEB_INF = "WEB-INF";
    private static final char SEPARATOR = '/';

    private JspWeb() {
    }

    /** 우리 JSP 파일(JSP 쪽 나무든 HTML 쪽 나무든)인가. */
    static boolean isJsp(@Nullable PsiFile file) {
        return file != null && file.getViewProvider().getBaseLanguage() == MoaJspLanguage.INSTANCE;
    }

    static boolean inJsp(@Nullable PsiElement element) {
        return element != null && element.isValid() && isJsp(element.getContainingFile());
    }

    /** 같은 파일의 JSP 쪽 나무. */
    static @Nullable MoaJspFile jspFile(@Nullable PsiFile file) {
        if (file == null) return null;
        return file.getViewProvider().getPsi(MoaJspLanguage.INSTANCE) instanceof MoaJspFile jsp ? jsp : null;
    }

    /** 디스크의 파일(자동 완성 중에는 사본이 아닌 원본). */
    static @Nullable VirtualFile virtualFile(@NotNull PsiFile file) {
        return file.getOriginalFile().getViewProvider().getVirtualFile();
    }

    /** 이 파일에서 위로 올라가며 처음 만나는, WEB-INF 폴더를 품은 폴더. 없으면 null. */
    static @Nullable VirtualFile root(@Nullable VirtualFile file) {
        VirtualFile dir = file == null ? null : file.getParent();
        while (dir != null) {
            VirtualFile webInf = dir.findChild(WEB_INF);
            if (webInf != null && webInf.isDirectory()) return dir;
            dir = dir.getParent();
        }
        return null;
    }

    /** 「/」로 시작하면 웹 뿌리에서, 아니면 이 파일의 폴더에서 찾는다. */
    static @Nullable VirtualFile find(@Nullable VirtualFile from, @NotNull String path) {
        if (from == null || path.isEmpty()) return null;
        boolean absolute = path.charAt(0) == SEPARATOR;
        VirtualFile base = absolute ? root(from) : from.getParent();
        return base == null ? null : base.findFileByRelativePath(absolute ? path.substring(1) : path);
    }
}
