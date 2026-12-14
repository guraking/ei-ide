package local.bootservers.jsp;

import com.intellij.lexer.DelegateLexer;
import com.intellij.lexer.Lexer;
import com.intellij.openapi.editor.colors.TextAttributesKey;
import com.intellij.openapi.fileTypes.SyntaxHighlighter;
import com.intellij.openapi.fileTypes.SyntaxHighlighterBase;
import com.intellij.openapi.project.Project;
import com.intellij.psi.tree.IElementType;
import com.intellij.testFramework.LightVirtualFile;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.plugins.textmate.TextMateService;
import org.jetbrains.plugins.textmate.language.syntax.highlighting.TextMateSyntaxHighlighterFactory;

import java.util.HashMap;
import java.util.Map;

/**
 * script · style 안 글을 TextMate 문법(JavaScript · CSS)으로 칠한다.
 * TextMate 의 조각 종류는 등록되지 않은 것이라 편집기 색 저장소에 못 들어간다. 그래서 등록된 우리 종류로 바꿔 내고,
 * 색을 물을 때 원래 종류로 되돌려 TextMate 에 묻는다.
 */
final class JspTextMateLayer extends SyntaxHighlighterBase {

    static final String SCRIPT_SAMPLE = "a.js";
    static final String STYLE_SAMPLE = "a.css";

    /** 바꿔 둘 종류의 최대 개수. IntelliJ 가 등록할 수 있는 종류는 모두 합쳐 15000 개쯤이라 넘으면 색 없는 한 종류로 모은다. */
    private static final int MAX_TYPES = 1000;
    private static final Map<IElementType, Mapped> TYPES = new HashMap<>();
    private static final IElementType PLAIN = new IElementType("MOA_JSP_TM_PLAIN", MoaJspLanguage.INSTANCE);

    private final SyntaxHighlighter delegate;

    private JspTextMateLayer(SyntaxHighlighter delegate) {
        this.delegate = delegate;
    }

    /** @param sample 문법을 고를 파일 이름(a.js · a.css). 그 문법이 없으면 null(색 없이 둔다). */
    static @Nullable SyntaxHighlighter of(@Nullable Project project, @NotNull String sample) {
        TextMateService service = TextMateService.getInstance();
        if (service == null || service.getLanguageDescriptorByFileName(sample) == null) return null;
        return new JspTextMateLayer(new TextMateSyntaxHighlighterFactory().getSyntaxHighlighter(project, new LightVirtualFile(sample)));
    }

    @Override
    public @NotNull Lexer getHighlightingLexer() {
        return new DelegateLexer(delegate.getHighlightingLexer()) {
            @Override
            public IElementType getTokenType() {
                IElementType type = super.getTokenType();
                return type == null ? null : mapped(type);
            }
        };
    }

    @Override
    public TextAttributesKey @NotNull [] getTokenHighlights(IElementType type) {
        return type instanceof Mapped mapped ? delegate.getTokenHighlights(mapped.original) : TextAttributesKey.EMPTY_ARRAY;
    }

    private static synchronized IElementType mapped(IElementType original) {
        Mapped mapped = TYPES.get(original);
        if (mapped != null) return mapped;
        if (TYPES.size() >= MAX_TYPES) return PLAIN;
        mapped = new Mapped(TYPES.size(), original);
        TYPES.put(original, mapped);
        return mapped;
    }

    private static final class Mapped extends IElementType {
        final IElementType original;

        Mapped(int number, IElementType original) {
            super("MOA_JSP_TM_" + number, MoaJspLanguage.INSTANCE);
            this.original = original;
        }
    }
}
