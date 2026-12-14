package local.bootservers.jsp;

import com.intellij.lexer.LexerBase;
import com.intellij.lexer.RestartableLexer;
import com.intellij.lexer.TokenIterator;
import com.intellij.psi.tree.IElementType;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * JspScan 을 IntelliJ 렉서로 감싼다. 상태가 조각을 모두 정하므로 어느 조각에서나 다시 시작할 수 있다
 * (편집기가 고친 줄 근처만 다시 읽는다. script 안 글이 길어도 처음부터 다시 읽지 않는다).
 */
public final class JspLexer extends LexerBase implements RestartableLexer {

    private static final int START_STATE = 0;

    private final JspScan scan;
    private CharSequence buffer;
    private int bufferEnd;

    /** @param split script · style 안 글을 따로 낸다(색 칠하기용). 나무를 만들 때는 false. */
    public JspLexer(boolean split) {
        scan = new JspScan(split);
    }

    @Override
    public void start(@NotNull CharSequence buffer, int startOffset, int endOffset, int initialState) {
        this.buffer = buffer;
        this.bufferEnd = endOffset;
        scan.start(buffer, startOffset, endOffset, initialState);
    }

    @Override
    public void start(@NotNull CharSequence buffer, int startOffset, int endOffset, int initialState, TokenIterator tokenIterator) {
        start(buffer, startOffset, endOffset, initialState);
    }

    @Override
    public int getStartState() {
        return START_STATE;
    }

    @Override
    public boolean isRestartableState(int state) {
        return true;
    }

    @Override
    public int getState() {
        return scan.state();
    }

    @Override
    public @Nullable IElementType getTokenType() {
        return JspTypes.byKind(scan.kind());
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
        return bufferEnd;
    }
}
