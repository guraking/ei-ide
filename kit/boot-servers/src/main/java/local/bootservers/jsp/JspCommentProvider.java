package local.bootservers.jsp;

import com.intellij.lang.Commenter;
import com.intellij.lang.Language;
import com.intellij.openapi.editor.Editor;
import com.intellij.psi.FileViewProvider;
import com.intellij.psi.PsiFile;
import com.intellij.psi.templateLanguages.MultipleLangCommentProvider;
import org.jetbrains.annotations.NotNull;

/**
 * JSP 파일에서는 줄이 HTML 이든 script 든 자바든 JSP 주석으로 감싼다.
 * JSP 주석은 서버가 페이지를 만들 때 통째로 빠지므로 어디에 써도 안전하고, HTML 주석과 달리 응답에 남지 않는다.
 */
public final class JspCommentProvider implements MultipleLangCommentProvider {

    private static final Commenter COMMENTER = new JspCommenter();

    @Override
    public Commenter getLineCommenter(@NotNull PsiFile file, @NotNull Editor editor, @NotNull Language lineStartLanguage,
                                      @NotNull Language lineEndLanguage) {
        return COMMENTER;
    }

    @Override
    public boolean canProcess(@NotNull PsiFile file, @NotNull FileViewProvider viewProvider) {
        return viewProvider.getBaseLanguage() == MoaJspLanguage.INSTANCE;
    }
}
