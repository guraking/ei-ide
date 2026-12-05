package local.moacomplete;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.components.PersistentStateComponent;
import com.intellij.openapi.components.State;
import com.intellij.openapi.components.Storage;
import org.jetbrains.annotations.NotNull;

import java.util.Locale;

/** Moa 코드 완성 설정(IDE 하나에 하나, options/moa-complete.xml). */
@State(name = "MoaCompleteSettings", storages = @Storage("moa-complete.xml"))
public final class Settings implements PersistentStateComponent<Settings.Values> {
    static final int MIN_DELAY_MS = 100;
    static final int MAX_DELAY_MS = 3000;

    /** 파일 종류 묶음. 확장자는 소문자. */
    enum Kind {
        JAVA("java"),
        XML("xml"),
        SQL("sql"),
        WEB("js", "jsx", "ts", "tsx", "vue", "html", "htm", "jsp", "css", "scss"),
        CONFIG("properties", "yml", "yaml", "json"),
        OTHER;

        private final String[] extensions;

        Kind(String... extensions) {
            this.extensions = extensions;
        }

        static Kind of(String extension) {
            String ext = extension == null ? "" : extension.toLowerCase(Locale.ROOT);
            for (Kind kind : values()) {
                for (String e : kind.extensions) {
                    if (e.equals(ext)) {
                        return kind;
                    }
                }
            }
            return OTHER;
        }
    }

    public static final class Values {
        public boolean enabled = true;
        /** 거짓이면 타자 칠 때는 안 보이고 Shift+Alt+\(인라인 완성 부르기)로만 부른다. */
        public boolean auto = true;
        public boolean multiline = true;
        public int delayMs = 300;
        public boolean java = true;
        public boolean xml = true;
        public boolean sql = true;
        public boolean web = true;
        public boolean config = true;
        public boolean other = false;
    }

    private Values values = new Values();

    static Settings get() {
        return ApplicationManager.getApplication().getService(Settings.class);
    }

    static Values values() {
        return get().values;
    }

    static boolean kindOn(Kind kind) {
        Values v = values();
        return switch (kind) {
            case JAVA -> v.java;
            case XML -> v.xml;
            case SQL -> v.sql;
            case WEB -> v.web;
            case CONFIG -> v.config;
            case OTHER -> v.other;
        };
    }

    static int delayMs() {
        return Math.max(MIN_DELAY_MS, Math.min(MAX_DELAY_MS, values().delayMs));
    }

    @Override
    public @NotNull Values getState() {
        return values;
    }

    @Override
    public void loadState(@NotNull Values state) {
        values = state;
    }
}
