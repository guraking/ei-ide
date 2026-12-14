package local.bootservers.jsp;

import com.intellij.extapi.psi.PsiFileBase;
import com.intellij.openapi.fileTypes.FileType;
import com.intellij.psi.FileViewProvider;
import com.intellij.psi.util.PsiTreeUtil;
import org.jetbrains.annotations.NotNull;

import java.util.List;

/** JSP 파일의 JSP 쪽 나무(HTML 쪽 나무는 같은 파일의 HTML 파일이다). */
public final class MoaJspFile extends PsiFileBase {

    MoaJspFile(@NotNull FileViewProvider viewProvider) {
        super(viewProvider, MoaJspLanguage.INSTANCE);
    }

    @Override
    public @NotNull FileType getFileType() {
        return MoaJspFileType.INSTANCE;
    }

    public @NotNull List<JspDirective> directives() {
        return PsiTreeUtil.getChildrenOfTypeAsList(this, JspDirective.class);
    }
}
