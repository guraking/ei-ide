package ei.db.gen;

import com.intellij.ide.util.PropertiesComponent;
import com.intellij.openapi.options.Configurable;
import com.intellij.openapi.options.ConfigurationException;
import com.intellij.ui.components.JBTextField;
import com.intellij.util.ui.FormBuilder;
import ei.db.EiDbBundle;
import org.jetbrains.annotations.Nls;

import javax.swing.JComponent;
import javax.swing.JPanel;
import java.util.regex.Pattern;

/**
 * 「기능 묶음 만들기 (만도)」 설정(IDE 전체): 당사 기본 패키지와 앱 이름.
 * 당사 공통 클래스의 import 는 이 두 값으로 만든다(소스에 회사 패키지를 적지 않는다).
 */
public final class HouseSettings {
  private HouseSettings() {}

  private static final String KEY_BASE = "ei.db.house.base";
  private static final String KEY_APP = "ei.db.house.app";
  static final Pattern PACKAGE = Pattern.compile("[a-z_][a-z0-9_]*(\\.[a-z_][a-z0-9_]*)*");
  static final Pattern APP = Pattern.compile("[a-z][a-z0-9]*");

  static String base() {
    return PropertiesComponent.getInstance().getValue(KEY_BASE, "").trim();
  }

  static String app() {
    return PropertiesComponent.getInstance().getValue(KEY_APP, "").trim();
  }

  /** 두 값이 다 있고 꼴이 맞으면 참. */
  static boolean ready() {
    return PACKAGE.matcher(base()).matches() && APP.matcher(app()).matches();
  }

  /** 설정 → 도구 → 기능 묶음 만들기 (만도). */
  public static final class Page implements Configurable {
    private JBTextField base;
    private JBTextField app;

    @Override
    public @Nls String getDisplayName() { return EiDbBundle.message("house.settings.title"); }

    @Override
    public JComponent createComponent() {
      base = new JBTextField();
      base.getEmptyText().setText(EiDbBundle.message("house.settings.base.empty"));
      app = new JBTextField();
      app.getEmptyText().setText(EiDbBundle.message("house.settings.app.empty"));
      reset();
      return FormBuilder.createFormBuilder()
          .addLabeledComponent(EiDbBundle.message("house.settings.base"), base)
          .addLabeledComponent(EiDbBundle.message("house.settings.app"), app)
          .addComponentFillVertically(new JPanel(), 0)
          .getPanel();
    }

    @Override
    public boolean isModified() {
      return !base.getText().trim().equals(base()) || !app.getText().trim().equals(app());
    }

    @Override
    public void apply() throws ConfigurationException {
      String b = base.getText().trim();
      String a = app.getText().trim();
      if (!b.isEmpty() && !PACKAGE.matcher(b).matches()) throw new ConfigurationException(EiDbBundle.message("house.settings.base.invalid"));
      if (!a.isEmpty() && !APP.matcher(a).matches()) throw new ConfigurationException(EiDbBundle.message("house.settings.app.invalid"));
      PropertiesComponent p = PropertiesComponent.getInstance();
      p.setValue(KEY_BASE, b, "");
      p.setValue(KEY_APP, a, "");
    }

    @Override
    public void reset() {
      base.setText(base());
      app.setText(app());
    }
  }
}
