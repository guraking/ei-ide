package local.bootservers.jsp;

import com.intellij.lang.Language;
import com.intellij.lang.LanguageParserDefinitions;
import com.intellij.lang.ParserDefinition;
import com.intellij.lang.html.HTMLLanguage;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.MultiplePsiFilesPerDocumentFileViewProvider;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiManager;
import com.intellij.psi.impl.source.PsiFileImpl;
import com.intellij.psi.templateLanguages.TemplateLanguageFileViewProvider;
import com.intellij.psi.tree.IElementType;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** JSP 파일 하나를 두 나무로 본다: JSP 나무(지시문 · 스크립팅 · EL)와 그 사이 글로 만든 HTML 나무. */
public final class JspFileViewProvider extends MultiplePsiFilesPerDocumentFileViewProvider implements TemplateLanguageFileViewProvider {

    /** 바탕 언어(JSP)가 먼저 오게 순서를 지킨다. */
    private static final Set<Language> LANGUAGES =
            Collections.unmodifiableSet(new LinkedHashSet<>(List.of(MoaJspLanguage.INSTANCE, HTMLLanguage.INSTANCE)));

    JspFileViewProvider(@NotNull PsiManager manager, @NotNull VirtualFile file, boolean physical) {
        super(manager, file, physical);
    }

    @Override
    public @NotNull Language getBaseLanguage() {
        return MoaJspLanguage.INSTANCE;
    }

    @Override
    public @NotNull Language getTemplateDataLanguage() {
        return HTMLLanguage.INSTANCE;
    }

    @Override
    public @NotNull Set<Language> getLanguages() {
        return LANGUAGES;
    }

    @Override
    protected @NotNull MultiplePsiFilesPerDocumentFileViewProvider cloneInner(@NotNull VirtualFile file) {
        return new JspFileViewProvider(getManager(), file, false);
    }

    @Override
    protected @Nullable PsiFile createFile(@NotNull Language language) {
        ParserDefinition definition = LanguageParserDefinitions.INSTANCE.forLanguage(language);
        if (definition == null) return null;
        PsiFile file = definition.createFile(this);
        if (language == HTMLLanguage.INSTANCE && file instanceof PsiFileImpl html) {
            html.setContentElementType(JspTypes.TEMPLATE_DATA);
        }
        return language == MoaJspLanguage.INSTANCE || language == HTMLLanguage.INSTANCE ? file : null;
    }

    @Override
    public @Nullable IElementType getContentElementType(@NotNull Language language) {
        return language == HTMLLanguage.INSTANCE ? JspTypes.TEMPLATE_DATA : null;
    }
}
