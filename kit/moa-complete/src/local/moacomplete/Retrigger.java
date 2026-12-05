package local.moacomplete;

import com.intellij.codeInsight.inline.completion.InlineCompletion;
import com.intellij.codeInsight.inline.completion.InlineCompletionEvent;
import com.intellij.codeInsight.inline.completion.InlineCompletionHandler;
import com.intellij.codeInsight.lookup.Lookup;
import com.intellij.codeInsight.lookup.LookupEvent;
import com.intellij.codeInsight.lookup.LookupListener;
import com.intellij.codeInsight.lookup.LookupManager;
import com.intellij.codeInsight.lookup.LookupManagerListener;
import com.intellij.codeInsight.template.TemplateManager;
import com.intellij.ide.DataManager;
import com.intellij.openapi.actionSystem.ActionManager;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.AnActionResult;
import com.intellij.openapi.actionSystem.CommonDataKeys;
import com.intellij.openapi.actionSystem.ex.AnActionListener;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.editor.Editor;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Set;

/**
 * IntelliJ 는 글자를 직접 칠 때(DocumentChange)만 인라인 완성을 묻는다. 붙여넣기와 자동완성 팝업에서 고르기 뒤에도
 * 「저절로 보이기」가 켜져 있으면 바로 부르기(DirectCall)를 한 번 보낸다.
 */
final class Retrigger {
    /** 붙여넣기 동작 id(편집기 · 일반 · 서식 없이 · 여러 개 중 골라). */
    private static final Set<String> PASTE_ACTIONS = Set.of("EditorPaste", "$Paste", "EditorPasteSimple", "PasteMultiple");

    private Retrigger() {
    }

    /** 지금 문서 변경 · 팝업 삽입 처리기가 모두 끝난 뒤(다음 화면 차례)에 묻는다. */
    private static void later(@Nullable Editor editor) {
        if (editor == null || editor.isDisposed() || editor.isViewer()) {
            return;
        }
        Settings.Values v = Settings.values();
        if (!v.enabled || !v.auto) {
            return;
        }
        ApplicationManager.getApplication().invokeLater(() -> {
            if (editor.isDisposed() || editor.getProject() == null) {
                return;
            }
            // 이름 바꾸기 · 라이브 템플릿 칸을 채우는 중에는 회색 글자가 칸 입력을 가린다.
            if (TemplateManager.getInstance(editor.getProject()).getActiveTemplate(editor) != null) {
                return;
            }
            // 팝업이 다시 떠 있으면(이어서 고르는 중) 묻지 않는다. 고르거나 닫으면 그때 다시 온다.
            if (LookupManager.getActiveLookup(editor) != null) {
                return;
            }
            InlineCompletionHandler handler = InlineCompletion.INSTANCE.getHandlerOrNull(editor);
            if (handler != null) {
                handler.invokeEvent(new InlineCompletionEvent.DirectCall(editor, editor.getCaretModel().getCurrentCaret(),
                        DataManager.getInstance().getDataContext(editor.getContentComponent())));
            }
        }, ApplicationManager.getApplication().getDisposed());
    }

    /** plugin.xml applicationListeners: 붙여넣기 뒤. */
    public static final class Paste implements AnActionListener {
        @Override
        public void afterActionPerformed(@NotNull AnAction action, @NotNull AnActionEvent event, @NotNull AnActionResult result) {
            if (result.isPerformed() && PASTE_ACTIONS.contains(ActionManager.getInstance().getId(action))) {
                later(event.getData(CommonDataKeys.EDITOR));
            }
        }
    }

    /** plugin.xml projectListeners: 자동완성 팝업에서 항목을 고른 뒤. */
    public static final class Lookups implements LookupManagerListener {
        @Override
        public void activeLookupChanged(@Nullable Lookup oldLookup, @Nullable Lookup newLookup) {
            // 코드 완성 팝업만 본다(이름 바꾸기 이름 고르기 같은 다른 목록은 빼고).
            if (newLookup == null || !newLookup.isCompletion()) {
                return;
            }
            newLookup.addLookupListener(new LookupListener() {
                @Override
                public void itemSelected(@NotNull LookupEvent event) {
                    later(event.getLookup().getEditor());
                }
            });
        }
    }
}
