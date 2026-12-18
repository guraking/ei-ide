package local.bootservers;

import com.intellij.openapi.actionSystem.ActionManager;
import com.intellij.openapi.actionSystem.ActionPlaces;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.CommonDataKeys;
import com.intellij.openapi.actionSystem.DataContext;
import com.intellij.openapi.actionSystem.DataKey;
import com.intellij.openapi.actionSystem.ex.ActionUtil;
import com.intellij.openapi.actionSystem.impl.SimpleDataContext;
import com.intellij.openapi.project.Project;
import org.jetbrains.annotations.Nullable;

import java.util.concurrent.atomic.AtomicReference;

/**
 * 이 PC 의 AI(ei-db 「AI 대화」 와 같은 엔진)에 한 번 묻는다. ei-db 의 EiDb.AiOneShot 동작을 이름으로 불러
 * 컴파일 의존 없이 잇는다. ei-db 가 없으면 available() 이 false 다.
 */
public final class MoaAi {

    private static final String ACTION_ID = "EiDb.AiOneShot";
    // ei-db AiActions.OneShot 의 데이터 이름과 같아야 한다
    private static final DataKey<String> TITLE = DataKey.create("moa.ai.title");
    private static final DataKey<String> SYSTEM = DataKey.create("moa.ai.system");
    private static final DataKey<String> USER = DataKey.create("moa.ai.user");
    private static final DataKey<AtomicReference<String>> ANSWER = DataKey.create("moa.ai.answer");

    private MoaAi() {
    }

    public static boolean available() {
        return ActionManager.getInstance().getAction(ACTION_ID) != null;
    }

    /** EDT 에서 부른다. 진행 창(취소 가능)을 띄워 기다리고 답을 준다. 취소 · 실패(알림은 ei-db 가 띄움)면 null. */
    public static @Nullable String ask(Project project, String title, String system, String user) {
        AnAction action = ActionManager.getInstance().getAction(ACTION_ID);
        if (action == null) {
            return null;
        }
        AtomicReference<String> answer = new AtomicReference<>();
        DataContext context = SimpleDataContext.builder()
                .add(CommonDataKeys.PROJECT, project)
                .add(TITLE, title)
                .add(SYSTEM, system)
                .add(USER, user)
                .add(ANSWER, answer)
                .build();
        ActionUtil.invokeAction(action, context, ActionPlaces.UNKNOWN, null, null);
        return answer.get();
    }
}
