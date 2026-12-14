package local.bootservers.jsp;

import com.intellij.codeInsight.AutoPopupController;
import com.intellij.codeInsight.completion.CompletionContributor;
import com.intellij.codeInsight.completion.CompletionParameters;
import com.intellij.codeInsight.completion.CompletionProvider;
import com.intellij.codeInsight.completion.CompletionResultSet;
import com.intellij.codeInsight.completion.CompletionType;
import com.intellij.codeInsight.completion.InsertHandler;
import com.intellij.codeInsight.lookup.LookupElement;
import com.intellij.codeInsight.lookup.LookupElementBuilder;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.editor.Editor;
import com.intellij.patterns.PlatformPatterns;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.tree.IElementType;
import com.intellij.util.ProcessingContext;
import org.jetbrains.annotations.NotNull;

import java.util.List;
import java.util.Set;

/** 지시문 완성: {@code <%@} 뒤 이름, 그 지시문의 속성 이름, 값이 정해진 속성의 값. 경로와 uri 는 참조가 완성한다. */
public final class JspDirectiveCompletion extends CompletionContributor {

    private static final Set<String> TAG_FILE_EXTENSIONS = Set.of("tag", "tagf");
    private static final String VALUE_QUOTES = "=\"\"";
    private static final char EQ = '=';

    /** 지시문 이름 뒤에 빈칸을 넣는다. */
    private static final InsertHandler<LookupElement> NAME_INSERT = (context, item) -> {
        Editor editor = context.getEditor();
        Document document = editor.getDocument();
        int offset = context.getTailOffset();
        if (offset >= document.getTextLength() || document.getCharsSequence().charAt(offset) != ' ') {
            document.insertString(offset, " ");
        }
        editor.getCaretModel().moveToOffset(offset + 1);
        AutoPopupController.getInstance(context.getProject()).scheduleAutoPopup(editor);
    };

    /** 속성 이름 뒤에 {@code =""} 를 넣고 따옴표 안에 선다. 이미 {@code =} 가 있으면 넣지 않는다. */
    private static final InsertHandler<LookupElement> ATTRIBUTE_INSERT = (context, item) -> {
        Editor editor = context.getEditor();
        Document document = editor.getDocument();
        int offset = context.getTailOffset();
        if (offset < document.getTextLength() && document.getCharsSequence().charAt(offset) == EQ) return;
        document.insertString(offset, VALUE_QUOTES);
        editor.getCaretModel().moveToOffset(offset + VALUE_QUOTES.length() - 1);
        AutoPopupController.getInstance(context.getProject()).scheduleAutoPopup(editor);
    };

    public JspDirectiveCompletion() {
        extend(CompletionType.BASIC, PlatformPatterns.psiElement().withLanguage(MoaJspLanguage.INSTANCE), new CompletionProvider<>() {
            @Override
            protected void addCompletions(@NotNull CompletionParameters parameters, @NotNull ProcessingContext context,
                                          @NotNull CompletionResultSet result) {
                PsiElement position = parameters.getPosition();
                IElementType type = position.getNode().getElementType();
                if (type == JspTypes.DIRECTIVE_NAME) {
                    for (String name : JspDirectiveNames.names(isTagFile(parameters.getOriginalFile()))) {
                        result.addElement(LookupElementBuilder.create(name).withInsertHandler(NAME_INSERT));
                    }
                } else if (type == JspTypes.ATTR_NAME && position.getParent() instanceof JspDirectiveAttribute attribute) {
                    attributeNames(attribute, result);
                } else if (type == JspTypes.ATTR_VALUE && position.getParent() instanceof JspDirectiveAttribute attribute) {
                    attributeValues(attribute, result);
                }
            }
        });
    }

    private static void attributeNames(JspDirectiveAttribute attribute, CompletionResultSet result) {
        JspDirective directive = attribute.directive();
        List<String> names = directive == null ? null : JspDirectiveNames.ATTRIBUTES.get(directive.getName());
        if (names == null) return;
        for (String name : names) {
            // 이미 쓴 속성은 다시 권하지 않는다(page 의 import 는 여러 번 쓸 수 있다).
            JspDirectiveAttribute written = directive.attribute(name);
            if (written != null && written != attribute && !JspDirectiveNames.REPEATABLE.equals(name)) continue;
            result.addElement(LookupElementBuilder.create(name).withInsertHandler(ATTRIBUTE_INSERT));
        }
    }

    private static void attributeValues(JspDirectiveAttribute attribute, CompletionResultSet result) {
        JspDirective directive = attribute.directive();
        String name = attribute.getName();
        if (directive != null && JspDirectiveNames.TAGLIB.equals(directive.getName()) && JspDirectiveNames.PREFIX.equals(name)) {
            String uri = directive.value(JspDirectiveNames.URI);
            String shortName = uri == null ? null : JspTaglibs.shortName(attribute.getProject(), uri);
            if (shortName != null) result.addElement(LookupElementBuilder.create(shortName));
            return;
        }
        List<String> values = JspDirectiveNames.VALUES.get(name);
        if (values == null) return;
        for (String value : values) {
            result.addElement(LookupElementBuilder.create(value));
        }
    }

    private static boolean isTagFile(PsiFile file) {
        String name = file.getName();
        int dot = name.lastIndexOf('.');
        return dot >= 0 && TAG_FILE_EXTENSIONS.contains(name.substring(dot + 1));
    }
}
