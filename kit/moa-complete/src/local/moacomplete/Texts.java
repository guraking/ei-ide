package local.moacomplete;

import com.intellij.DynamicBundle;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.PropertyKey;

/** 화면 글 묶음(resources/messages/MoaCompleteBundle.properties). 화면 글은 한국어 하나뿐이다. */
final class Texts extends DynamicBundle {
    private static final String BUNDLE = "messages.MoaCompleteBundle";
    private static final Texts INSTANCE = new Texts();

    private Texts() {
        super(Texts.class, BUNDLE);
    }

    static @Nls @NotNull String get(@NotNull @PropertyKey(resourceBundle = BUNDLE) String key, Object @NotNull ... params) {
        return INSTANCE.getMessage(key, params);
    }
}
