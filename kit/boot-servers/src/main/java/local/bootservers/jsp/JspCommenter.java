package local.bootservers.jsp;

import com.intellij.lang.Commenter;
import org.jetbrains.annotations.Nullable;

/** JSP 주석 {@code <%-- … --%>}. 줄 주석이 없어서 Ctrl+/ 도 줄마다 이 주석으로 감싼다. */
public final class JspCommenter implements Commenter {

    static final String PREFIX = "<%--";
    static final String SUFFIX = "--%>";

    @Override
    public @Nullable String getLineCommentPrefix() {
        return null;
    }

    @Override
    public String getBlockCommentPrefix() {
        return PREFIX;
    }

    @Override
    public String getBlockCommentSuffix() {
        return SUFFIX;
    }

    @Override
    public @Nullable String getCommentedBlockCommentPrefix() {
        return null;
    }

    @Override
    public @Nullable String getCommentedBlockCommentSuffix() {
        return null;
    }
}
