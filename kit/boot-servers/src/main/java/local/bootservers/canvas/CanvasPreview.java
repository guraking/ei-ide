package local.bootservers.canvas;

import local.bootservers.BootServersBundle;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.util.Disposer;
import com.intellij.openapi.util.io.FileUtil;
import com.intellij.openapi.util.io.FileUtilRt;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.jcef.JBCefApp;
import com.intellij.ui.jcef.JBCefBrowser;
import org.cef.CefSettings;
import org.cef.browser.CefBrowser;
import org.cef.callback.CefBeforeDownloadCallback;
import org.cef.callback.CefDownloadItem;
import org.cef.callback.CefDownloadItemCallback;
import org.cef.handler.CefDisplayHandlerAdapter;
import org.cef.handler.CefDownloadHandler;
import org.jetbrains.annotations.Nullable;

import javax.swing.JComponent;
import javax.swing.SwingConstants;
import java.io.File;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/** 캔버스 예제가 실제로 도는 화면(JCEF). 창이 닫히면 페이지도 닫힌다. 내장 브라우저가 없는 IDE 에서는 안내 글만 보인다. */
final class CanvasPreview implements Disposable {

    private static final String BLANK = "<!DOCTYPE html><html><body></body></html>";
    private static final String DOWNLOADS = "Downloads";

    private final @Nullable JBCefBrowser browser;
    private final JComponent component;

    /** onError 는 (코드의 줄, 0부터, 모르면 음수, 에러 메시지), onSaved 는 예제가 저장한 파일의 경로. 둘 다 브라우저 스레드에서 부른다. */
    CanvasPreview(Disposable parent, BiConsumer<Integer, String> onError, Consumer<String> onSaved) {
        Disposer.register(parent, this);
        if (!JBCefApp.isSupported()) {
            browser = null;
            component = new JBLabel(BootServersBundle.message("canvas.no.jcef"), SwingConstants.CENTER);
            return;
        }
        browser = new JBCefBrowser();
        Disposer.register(this, browser);
        browser.getJBCefClient().addDisplayHandler(new CefDisplayHandlerAdapter() {
            @Override
            public boolean onConsoleMessage(CefBrowser b, CefSettings.LogSeverity level, String message, String source, int line) {
                if (level == CefSettings.LogSeverity.LOGSEVERITY_ERROR) {
                    onError.accept(line - 1 - CanvasExamples.htmlLinesBefore(), message);
                }
                return false;
            }
        }, browser.getCefBrowser());
        browser.getJBCefClient().addDownloadHandler(new Downloads(onSaved), browser.getCefBrowser());
        component = browser.getComponent();
    }

    boolean supported() {
        return browser != null;
    }

    JComponent component() {
        return component;
    }

    void show(String html) {
        if (browser != null) {
            browser.loadHTML(html);
        }
    }

    void stop() {
        show(BLANK);
    }

    /** 도는 예제의 option 값을 그 자리에서 바꾼다. value 는 JavaScript 값. */
    void set(String key, String value) {
        if (browser != null) {
            browser.getCefBrowser().executeJavaScript("if (typeof option !== 'undefined') { option." + key + " = " + value + "; }", "", 0);
        }
    }

    @Override
    public void dispose() {
    }

    /** 예제의 저장 버튼. 내장 브라우저는 저장할 곳을 알려 주지 않으면 아무것도 하지 않는다. */
    private record Downloads(Consumer<String> onSaved) implements CefDownloadHandler {

        @Override
        public boolean onBeforeDownload(CefBrowser b, CefDownloadItem item, String name, CefBeforeDownloadCallback callback) {
            File dir = new File(System.getProperty("user.home"), DOWNLOADS);
            FileUtil.createDirectory(dir);
            callback.Continue(FileUtil.findSequentNonexistentFile(dir, FileUtilRt.getNameWithoutExtension(name), FileUtilRt.getExtension(name)).getPath(), false);
            return true;
        }

        @Override
        public void onDownloadUpdated(CefBrowser b, CefDownloadItem item, CefDownloadItemCallback callback) {
            if (item.isComplete()) {
                onSaved.accept(item.getFullPath());
            }
        }
    }
}
