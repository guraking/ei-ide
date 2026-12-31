package ei.db.ai.ide;

import com.intellij.ide.util.PropertiesComponent;
import com.intellij.openapi.fileChooser.FileChooserDescriptorFactory;
import com.intellij.openapi.options.Configurable;
import com.intellij.openapi.options.ConfigurationException;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.ui.TextFieldWithBrowseButton;
import com.intellij.ui.components.JBCheckBox;
import com.intellij.ui.components.JBLabel;
import com.intellij.util.ui.FormBuilder;
import ei.db.EiDbBundle;
import ei.db.ai.AiEngine;
import org.jetbrains.annotations.Nls;

import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JPanel;
import java.awt.FlowLayout;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;

/**
 * 설정 → 도구 → Moa AI: AI 도우미 폴더와 지금 AI 를 쓸 수 있는지. AI 메뉴가 숨겨져 있어도 이 화면은 보인다(다시 켜는 길).
 */
public final class AiSettings {
  private AiSettings() {}

  public static final class Page implements Configurable {
    private TextFieldWithBrowseButton folder;
    private TextFieldWithBrowseButton md;
    private JBCheckBox hide;
    private JBLabel status;

    @Override
    public @Nls String getDisplayName() { return EiDbBundle.message("ai.settings.title"); }

    @Override
    public JComponent createComponent() {
      folder = new TextFieldWithBrowseButton();
      folder.addBrowseFolderListener(null, FileChooserDescriptorFactory.createSingleFolderDescriptor());
      md = new TextFieldWithBrowseButton();
      md.addBrowseFolderListener(null, FileChooserDescriptorFactory.createSingleFolderDescriptor());
      hide = new JBCheckBox(EiDbBundle.message("ai.settings.hide"));
      status = new JBLabel();
      status.setAllowAutoWrapping(true);
      JButton check = new JButton(EiDbBundle.message("ai.settings.check"));
      check.addActionListener(e -> check());
      reset();
      return FormBuilder.createFormBuilder()
        .addComponent(hide)
        .addLabeledComponent(EiDbBundle.message("ai.settings.folder"), folder)
        .addComponent(status)
        .addComponent(row(check))
        .addLabeledComponent(EiDbBundle.message("ai.settings.md"), md)
        .addComponentFillVertically(new JBLabel(), 0)
        .getPanel();
    }

    /** 단추는 제 폭으로(줄 폭으로 늘이지 않는다). */
    private static JPanel row(JComponent c) {
      JPanel p = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
      p.add(c);
      return p;
    }

    @Override
    public boolean isModified() {
      return !folder.getText().trim().equals(shown()) || hide.isSelected() != hidden() || !md.getText().trim().equals(AiMdFiles.common().toString());
    }

    @Override
    public void apply() throws ConfigurationException {
      String text = folder.getText().trim();
      boolean folderChanged = !text.equals(shown());
      Path dir = null;
      if (folderChanged && !text.isEmpty()) {
        try {
          dir = Path.of(text);
        }
        catch (InvalidPathException e) {
          throw new ConfigurationException(EiDbBundle.message("ai.folder.invalid", text));
        }
        if (!AiEngine.isHome(dir)) throw new ConfigurationException(EiDbBundle.message("ai.folder.invalid", text));
      }
      Path into = null;
      String kept = md.getText().trim();
      if (!kept.isEmpty() && !kept.equals(AiMdFiles.common().toString())) {
        into = AiMdFiles.path(kept);
        if (into == null || !AiMdFiles.writable(into)) throw new ConfigurationException(EiDbBundle.message("ai.settings.md.invalid", kept));
      }
      if (into != null || kept.isEmpty()) AiMdFiles.chooseCommon(into);
      md.setText(AiMdFiles.common().toString());
      PropertiesComponent p = PropertiesComponent.getInstance();
      p.setValue(AiAvailability.HIDE_KEY, hide.isSelected());
      if (folderChanged) {
        if (dir == null) p.unsetValue(AiChatWindow.HOME_KEY);
        else p.setValue(AiChatWindow.HOME_KEY, dir.toAbsolutePath().toString());
        // 비웠어도 도우미 프로그램이 적어 둔 폴더가 있으면 그것을 쓴다.
        folder.setText(shown());
        if (!hide.isSelected()) check();
      }
      AiAvailability.hideChanged();
      showStatus();
    }

    /** 엔진을 --version 으로 한 번 실행해 본다(1초 남짓). */
    private void check() {
      ProgressManager.getInstance().runProcessWithProgressSynchronously(AiAvailability::recheck,
                                                                        EiDbBundle.message("ai.settings.checking"), false, null);
      showStatus();
    }

    @Override
    public void reset() {
      folder.setText(shown());
      md.setText(AiMdFiles.common().toString());
      hide.setSelected(hidden());
      showStatus();
    }

    private static boolean hidden() {
      return PropertiesComponent.getInstance().getBoolean(AiAvailability.HIDE_KEY);
    }

    private static String shown() {
      Path home = AiChatWindow.home();
      return home == null ? "" : home.toString();
    }

    private void showStatus() {
      status.setText(EiDbBundle.message(switch (AiAvailability.state()) {
        case HIDDEN -> "ai.state.hidden";
        case NO_FOLDER -> "ai.state.no.folder";
        case NOT_CHECKED -> "ai.state.not.checked";
        case BLOCKED -> "ai.state.blocked";
        case USABLE -> "ai.state.usable";
      }));
    }
  }
}
