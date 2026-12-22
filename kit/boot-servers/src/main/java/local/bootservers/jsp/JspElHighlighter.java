package local.bootservers.jsp;

import com.intellij.lexer.Lexer;
import com.intellij.lexer.LexerBase;
import com.intellij.openapi.editor.DefaultLanguageHighlighterColors;
import com.intellij.openapi.editor.colors.TextAttributesKey;
import com.intellij.openapi.fileTypes.SyntaxHighlighterBase;
import com.intellij.psi.TokenType;
import com.intellij.psi.tree.IElementType;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/** {@code ${…}} 안 글의 색: 키워드(empty · not · eq …) · 글 · 숫자. 나머지는 EL 바탕색 그대로다. */
public final class JspElHighlighter extends SyntaxHighlighterBase {

    public static final TextAttributesKey KEYWORD =
            TextAttributesKey.createTextAttributesKey("MOA_JSP_EL_KEYWORD", DefaultLanguageHighlighterColors.KEYWORD);
    public static final TextAttributesKey STRING =
            TextAttributesKey.createTextAttributesKey("MOA_JSP_EL_STRING", DefaultLanguageHighlighterColors.STRING);
    public static final TextAttributesKey NUMBER =
            TextAttributesKey.createTextAttributesKey("MOA_JSP_EL_NUMBER", DefaultLanguageHighlighterColors.NUMBER);

    private static final IElementType KEYWORD_TOKEN = new IElementType("MOA_JSP_EL_KEYWORD", MoaJspLanguage.INSTANCE);
    private static final IElementType STRING_TOKEN = new IElementType("MOA_JSP_EL_STRING", MoaJspLanguage.INSTANCE);
    private static final IElementType NUMBER_TOKEN = new IElementType("MOA_JSP_EL_NUMBER", MoaJspLanguage.INSTANCE);
    private static final IElementType OTHER_TOKEN = new IElementType("MOA_JSP_EL_OTHER", MoaJspLanguage.INSTANCE);

    @Override
    public @NotNull Lexer getHighlightingLexer() {
        return new ElLexer();
    }

    @Override
    public TextAttributesKey @NotNull [] getTokenHighlights(IElementType type) {
        if (type == KEYWORD_TOKEN) return pack(KEYWORD);
        if (type == STRING_TOKEN) return pack(STRING);
        if (type == NUMBER_TOKEN) return pack(NUMBER);
        return TextAttributesKey.EMPTY_ARRAY;
    }

    /** ElScan 을 인텔리제이 렉서로 감싼다. 조각마다 상태가 없어 아무 조각에서나 다시 시작할 수 있다. */
    private static final class ElLexer extends LexerBase {

        private final ElScan scan = new ElScan();
        private CharSequence buffer;
        private int end;

        @Override
        public void start(@NotNull CharSequence buffer, int startOffset, int endOffset, int initialState) {
            this.buffer = buffer;
            this.end = endOffset;
            scan.start(buffer, startOffset, endOffset);
        }

        @Override
        public int getState() {
            return 0;
        }

        @Override
        public @Nullable IElementType getTokenType() {
            return switch (scan.kind()) {
                case ElScan.END -> null;
                case ElScan.SPACE -> TokenType.WHITE_SPACE;
                case ElScan.KEYWORD -> KEYWORD_TOKEN;
                case ElScan.STRING -> STRING_TOKEN;
                case ElScan.NUMBER -> NUMBER_TOKEN;
                default -> OTHER_TOKEN;
            };
        }

        @Override
        public int getTokenStart() {
            return scan.tokenStart();
        }

        @Override
        public int getTokenEnd() {
            return scan.tokenEnd();
        }

        @Override
        public void advance() {
            scan.advance();
        }

        @Override
        public @NotNull CharSequence getBufferSequence() {
            return buffer;
        }

        @Override
        public int getBufferEnd() {
            return end;
        }
    }
}
