package local.bootservers.jsp;

import com.intellij.lang.ASTNode;
import com.intellij.lang.injection.MultiHostInjector;
import com.intellij.lang.injection.MultiHostRegistrar;
import com.intellij.lang.java.JavaLanguage;
import com.intellij.openapi.util.Key;
import com.intellij.openapi.util.TextRange;
import com.intellij.psi.PsiElement;
import com.intellij.psi.impl.source.tree.injected.InjectionRegistrarImpl;
import com.intellij.psi.impl.source.tree.injected.InjectionResult;
import org.jetbrains.annotations.NotNull;

import java.lang.ref.SoftReference;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * 스크립팅 안 글을 자바로 읽게 한다(완성 · 이동 · 문법 오류).
 * 한 파일의 스크립틀릿 · 식은 모두 이어져 서비스 메서드 하나의 몸통이 되므로, HTML 을 사이에 둔 {@code <% if (a) { %> … <% } %>} 도 한 문장이다.
 * 선언들은 따로 이어져 클래스 몸통이 되고, 스크립틀릿 쪽 클래스에도 같은 글이 들어 있어 선언한 메서드 · 필드를 스크립틀릿에서 쓸 수 있다.
 */
public final class JspJavaInjector implements MultiHostInjector {

    /** 고칠 수 있는 자리 하나와 그 앞뒤에 붙는 글. */
    private record Place(StringBuilder prefix, JspScripting host, StringBuilder suffix) {
    }

    /** 한 번 만든 자바 글. stamp 는 만들 때의 PSI 변경 횟수다(달라지면 다시 만든다). */
    private record Built(long stamp, SoftReference<InjectionResult> result) {
    }

    private static final Key<Built> SCRIPTLETS = Key.create("moa.jsp.java.scriptlets");
    private static final Key<Built> DECLARATIONS = Key.create("moa.jsp.java.declarations");

    @Override
    public @NotNull List<? extends Class<? extends PsiElement>> elementsToInjectIn() {
        return List.of(JspScripting.class);
    }

    @Override
    public void getLanguagesToInject(@NotNull MultiHostRegistrar registrar, @NotNull PsiElement context) {
        if (!(context instanceof JspScripting host) || !host.isValidHost() || !(context.getContainingFile() instanceof MoaJspFile file)) {
            return;
        }
        boolean declarations = host.isDeclaration();
        // 한 파일의 스크립팅은 모두 같은 자바 글 하나가 된다. 스크립팅마다 다시 만들지 않고 처음 만든 것을 돌려 쓴다
        // (스크립틀릿이 수백 개인 JSP 에서 스크립틀릿 수만큼 자바 글을 다시 읽지 않게).
        InjectionRegistrarImpl platform = registrar instanceof InjectionRegistrarImpl impl ? impl : null;
        Key<Built> key = declarations ? DECLARATIONS : SCRIPTLETS;
        long stamp = file.getManager().getModificationTracker().getModificationCount();
        Built built = file.getUserData(key);
        InjectionResult ready = built == null || built.stamp() != stamp ? null : built.result().get();
        if (platform != null && ready != null && ready.isValid()) {
            platform.addToResults(ready);
            return;
        }
        JspJavaPage page = JspJavaPage.of(file);
        StringBuilder head = new StringBuilder(page.header());
        if (!declarations) {
            for (JspJavaPage.Piece piece : page.pieces()) {
                if (piece.declaration()) head.append(piece.code()).append(JspJavaPage.PIECE_END);
            }
            head.append(page.methodOpen(file));
        }
        List<Place> places = new ArrayList<>();
        StringBuilder pending = head;
        for (JspJavaPage.Piece piece : page.pieces()) {
            if (piece.declaration() != declarations) continue;
            String before = piece.expression() ? JspJavaPage.EXPRESSION_OPEN : "";
            String after = piece.expression() ? JspJavaPage.EXPRESSION_CLOSE : JspJavaPage.PIECE_END;
            if (piece.host() == null) {
                // include 한 파일의 조각은 다음 자리의 앞 글(마지막이면 끝 글)로 들어간다.
                pending.append(before).append(piece.code()).append(after);
            } else {
                places.add(new Place(pending.append(before), piece.host(), new StringBuilder(after)));
                pending = new StringBuilder();
            }
        }
        boolean found = false;
        for (Place place : places) {
            found |= place.host() == host;
        }
        if (!found) return;
        StringBuilder tail = places.get(places.size() - 1).suffix();
        tail.append(pending);
        if (!declarations) tail.append(JspJavaPage.methodClose());
        tail.append(JspJavaPage.CLASS_CLOSE);

        registrar.startInjecting(JavaLanguage.INSTANCE);
        for (int i = 0; i < places.size(); i++) {
            Place place = places.get(i);
            // 자리에 든 스크립팅은 모두 isValidHost 라 안 글이 있다.
            ASTNode body = Objects.requireNonNull(place.host().bodyNode());
            TextRange range = TextRange.from(body.getStartOffset() - place.host().getNode().getStartOffset(), body.getTextLength());
            registrar.addPlace(place.prefix().toString(), place.suffix().toString(), place.host(), range);
        }
        registrar.doneInjecting();
        InjectionResult result = platform == null ? null : platform.getInjectedResult();
        if (result != null) file.putUserData(key, new Built(stamp, new SoftReference<>(result)));
    }
}
