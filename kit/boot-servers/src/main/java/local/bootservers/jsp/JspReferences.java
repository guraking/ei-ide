package local.bootservers.jsp;

import com.intellij.openapi.util.SystemInfo;
import com.intellij.openapi.util.TextRange;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiDirectory;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiFileSystemItem;
import com.intellij.psi.PsiReference;
import com.intellij.psi.PsiReferenceBase;
import com.intellij.psi.impl.source.resolve.reference.impl.providers.FileReferenceSet;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Collection;
import java.util.List;

/** 지시문 속성 값이 가리키는 것: include 의 파일, taglib 의 태그 폴더와 TLD. */
final class JspReferences {

    private JspReferences() {
    }

    static PsiReference @NotNull [] of(@NotNull JspDirectiveAttribute attribute) {
        JspDirective directive = attribute.directive();
        TextRange range = attribute.valueRange();
        String value = attribute.value();
        if (directive == null || range == null || value == null) return PsiReference.EMPTY_ARRAY;
        String directiveName = directive.getName();
        String name = attribute.getName();
        if (JspDirectiveNames.INCLUDE.equals(directiveName) && JspDirectiveNames.FILE.equals(name)
                || JspDirectiveNames.TAGLIB.equals(directiveName) && JspDirectiveNames.TAGDIR.equals(name)) {
            return paths(attribute, value, range.getStartOffset(), false);
        }
        if (JspDirectiveNames.TAGLIB.equals(directiveName) && JspDirectiveNames.URI.equals(name)) {
            return new PsiReference[]{new TldReference(attribute, range)};
        }
        return PsiReference.EMPTY_ARRAY;
    }

    /**
     * 경로의 조각마다 파일 참조를 만든다. 「/」로 시작하면 웹 뿌리(WEB-INF 를 품은 폴더)에서 찾고,
     * 웹 뿌리를 모르면 못 찾아도 오류로 보이지 않게 한다.
     *
     * @param soft 못 찾아도 오류로 보이지 않는다(서블릿 주소일 수도 있는 경로)
     */
    static PsiReference @NotNull [] paths(@NotNull PsiElement element, @NotNull String text, int startInElement, boolean soft) {
        PsiFile file = element.getContainingFile();
        VirtualFile root = file == null ? null : JspWeb.root(JspWeb.virtualFile(file));
        PsiDirectory rootDirectory = root == null ? null : element.getManager().findDirectory(root);
        FileReferenceSet set = new FileReferenceSet(text, element, startInElement, null, SystemInfo.isFileSystemCaseSensitive, false) {
            @Override
            public @NotNull Collection<PsiFileSystemItem> computeDefaultContexts() {
                if (isAbsolutePathReference() && rootDirectory != null) return List.of(rootDirectory);
                return super.computeDefaultContexts();
            }

            @Override
            protected boolean isSoft() {
                return soft || isAbsolutePathReference() && rootDirectory == null;
            }
        };
        return set.getAllReferences();
    }

    /** taglib 의 uri → 그 TLD 파일. 파일로 없는 것(곁들인 JSTL 등)은 가리키는 곳이 없고 오류로도 보이지 않는다. */
    private static final class TldReference extends PsiReferenceBase<JspDirectiveAttribute> {

        TldReference(@NotNull JspDirectiveAttribute element, @NotNull TextRange range) {
            super(element, range, true);
        }

        @Override
        public @Nullable PsiElement resolve() {
            PsiFile file = getElement().getContainingFile();
            JspTaglibs.Lib lib = file == null ? null : JspTaglibs.byUri(file, getValue());
            VirtualFile tld = lib == null ? null : lib.file();
            return tld == null || !tld.isValid() ? null : getElement().getManager().findFile(tld);
        }

        @Override
        public Object @NotNull [] getVariants() {
            return JspTaglibs.uris(getElement().getProject()).toArray();
        }
    }
}
