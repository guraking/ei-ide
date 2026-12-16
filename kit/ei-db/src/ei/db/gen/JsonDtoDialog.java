package ei.db.gen;

import com.intellij.openapi.ui.ComboBox;
import com.intellij.ide.util.PropertiesComponent;
import com.intellij.openapi.fileChooser.FileChooserDescriptorFactory;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.openapi.ui.Messages;
import com.intellij.openapi.ui.TextFieldWithBrowseButton;
import com.intellij.openapi.ui.ValidationInfo;
import com.intellij.ui.components.JBCheckBox;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.JBScrollPane;
import com.intellij.ui.components.JBTextArea;
import com.intellij.ui.components.JBTextField;
import com.intellij.util.ui.FormBuilder;
import com.intellij.util.ui.JBUI;
import ei.db.EiDbBundle;
import ei.db.Notify;

import org.jetbrains.annotations.Nullable;

import javax.swing.JComponent;
import javax.swing.JPanel;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.GridLayout;
import java.io.IOException;
import java.util.List;
import java.util.regex.Pattern;

/** 붙여 넣은 JSON 으로 DTO 파일 하나(중첩 객체는 안쪽 static 클래스)를 만든다. 글은 JsonDto 가 만든다. */
final class JsonDtoDialog extends DialogWrapper {

  /** 열 때의 기본값: 생성 루트, 자바 소스 루트(절대 경로), 패키지. */
  record Start(Targets.Roots roots, String javaRoot, String pkg, List<Targets.Backend> backends, String backend) {}

  private static final Pattern IDENT = Pattern.compile("[A-Za-z_$][\\w$]*");
  private static final Pattern PACKAGE = Pattern.compile("([A-Za-z_$][\\w$]*(\\.[A-Za-z_$][\\w$]*)*)?");
  private static final String DEFAULT_CLASS = "ResponseDto";
  /** 대화창 첫 폭과 왼쪽 칸 비율(칸 폭은 분할선으로 바꾼다). */
  /** 왼쪽 칸 처음 비율(끌어 바꾼 비율은 기억한다). */
  private static final float SPLIT = 0.42f;
  /** 처음 열 때 화면 폭 · 높이에 대한 창 크기 비율. 사용자가 바꾼 크기는 IntelliJ 가 기억한다. */
  private static final double FIRST_WIDTH_RATIO = 0.65;
  private static final double FIRST_HEIGHT_RATIO = 0.6;
  private static final String DIMENSION_KEY = "ei.db.gen.JsonDtoDialog";

  private final Project project;
  private final List<Targets.Backend> backends;
  private Targets.Roots roots;
  private String javaRoot;
  private final ComboBox<String> backendBox = new ComboBox<>();

  private final JBTextField classField = new JBTextField(DEFAULT_CLASS);
  private final JBTextField packageField = new JBTextField();
  private final TextFieldWithBrowseButton locationField = new TextFieldWithBrowseButton();
  private final JBTextArea jsonArea = new JBTextArea();
  private final JBCheckBox lombok = new JBCheckBox("Lombok @Getter @Setter", true);
  private Preview preview;

  JsonDtoDialog(Project project, Start start) {
    super(project, true);
    this.project = project;
    this.backends = start.backends();
    this.roots = start.roots();
    this.javaRoot = start.javaRoot();
    packageField.setText(start.pkg());
    locationField.setText(location());
    for (Targets.Backend b : backends) backendBox.addItem(b.name());
    backendBox.setSelectedItem(start.backend());
    backendBox.addActionListener(e -> {
      int i = backendBox.getSelectedIndex();
      if (i >= 0 && !backends.get(i).roots().equals(roots)) useBackend(backends.get(i));
    });
    setTitle(EiDbBundle.message("jsondto.title"));
    setOKButtonText(EiDbBundle.message("common.generate"));
    setCancelButtonText(EiDbBundle.message("common.cancel"));
    init();
    refresh();
  }

  /** 이 백엔드에 만든다: 패키지 · 위치를 그 백엔드 기준으로 다시 채운다. */
  private void useBackend(Targets.Backend b) {
    roots = b.roots();
    javaRoot = roots.java();
    packageField.setText(roots.basePackage() + ".dto");
    locationField.setText(location());
  }

  private String location() {
    String p = pkg();
    return roots.rel(p.isEmpty() ? javaRoot : javaRoot + "/" + p.replace('.', '/'));
  }

  @Override
  protected @Nullable String getDimensionServiceKey() { return DIMENSION_KEY; }

  @Override
  public Dimension getInitialSize() { return Ui.firstSize(FIRST_WIDTH_RATIO, FIRST_HEIGHT_RATIO); }

  @Override
  protected JComponent createCenterPanel() {
    preview = new Preview(project, "java", getDisposable());
    locationField.addBrowseFolderListener(project, FileChooserDescriptorFactory.createSingleFolderDescriptor().withTitle(EiDbBundle.message("jsondto.location.title")));
    Ui.onChange(classField, this::refresh);
    Ui.onChange(packageField, () -> {
      locationField.setText(location());
      refresh();
    });
    Ui.onChange(jsonArea, this::refresh);
    lombok.addActionListener(e -> refresh());

    JPanel top = new JPanel(new GridLayout(1, 4, JBUI.scale(16), 0));
    top.add(labeled(EiDbBundle.message("feature.backend"), backendBox));
    top.add(labeled(EiDbBundle.message("common.class.name"), classField));
    top.add(labeled(EiDbBundle.message("common.package"), packageField));
    top.add(labeled(EiDbBundle.message("common.location"), locationField));

    jsonArea.setFont(Ui.mono());
    JPanel left = new JPanel(new BorderLayout(0, JBUI.scale(8)));
    left.add(new JBLabel(EiDbBundle.message("jsondto.paste.label")), BorderLayout.NORTH);
    left.add(new JBScrollPane(jsonArea), BorderLayout.CENTER);
    left.add(lombok, BorderLayout.SOUTH);
    left.setBorder(JBUI.Borders.emptyRight(10));

    JComponent right = preview.component();
    right.setBorder(JBUI.Borders.merge(right.getBorder(), JBUI.Borders.emptyLeft(10), false));
    JComponent body = Ui.split("jsondto", SPLIT, left, right);

    JPanel root = new JPanel(new BorderLayout(0, JBUI.scale(12)));
    root.add(top, BorderLayout.NORTH);
    root.add(body, BorderLayout.CENTER);
    return root;
  }

  @Override
  public JComponent getPreferredFocusedComponent() {
    return jsonArea;
  }

  private static JComponent labeled(String label, JComponent field) {
    return FormBuilder.createFormBuilder().addLabeledComponent(label, field, true).getPanel();
  }

  private String cls() { return classField.getText().strip(); }

  private String pkg() { return packageField.getText().strip(); }

  private String dtoText() throws JsonDto.JsonException {
    return JsonDto.dto(jsonArea.getText(), pkg(), cls(), lombok.isSelected());
  }

  private void refresh() {
    if (preview == null) return;
    if (jsonArea.getText().isBlank()) {
      preview.setText(EiDbBundle.message("jsondto.preview.empty"));
      return;
    }
    try {
      preview.setText(dtoText());
    } catch (JsonDto.JsonException e) {
      preview.setText(EiDbBundle.message("jsondto.preview.error", e.getMessage()));
    }
  }

  @Override
  protected ValidationInfo doValidate() {
    if (!IDENT.matcher(cls()).matches()) return new ValidationInfo(EiDbBundle.message("common.class.name.invalid"), classField);
    if (!PACKAGE.matcher(pkg()).matches()) return new ValidationInfo(EiDbBundle.message("common.package.invalid"), packageField);
    if (locationField.getText().isBlank()) return new ValidationInfo(EiDbBundle.message("common.location.empty"), locationField);
    if (!roots.valid(locationField.getText())) return new ValidationInfo(EiDbBundle.message("mapper.bad.path.sentence"), locationField);
    if (jsonArea.getText().isBlank()) return new ValidationInfo(EiDbBundle.message("jsondto.json.empty"), jsonArea);
    try {
      dtoText();
    } catch (JsonDto.JsonException e) {
      return new ValidationInfo(EiDbBundle.message("jsondto.error", e.getMessage()), jsonArea);
    }
    return null;
  }

  @Override
  protected void doOKAction() {
    String path = roots.abs(locationField.getText()) + "/" + cls() + ".java";
    String text;
    try {
      text = dtoText();
    } catch (JsonDto.JsonException e) {
      setErrorText(EiDbBundle.message("jsondto.error", e.getMessage()), jsonArea);
      return;
    }
    boolean exists = Targets.exists(path);
    if (exists && Messages.showYesNoDialog(project, EiDbBundle.message("common.overwrite.confirm", roots.rel(path)), EiDbBundle.message("jsondto.title"),
                                           EiDbBundle.message("common.overwrite"), EiDbBundle.message("common.cancel"), Messages.getWarningIcon()) != Messages.YES) {
      return;
    }
    try {
      Targets.write(project, EiDbBundle.message("jsondto.title"), List.of(new Targets.Job(path, text, true)));
    } catch (IOException e) {
      setErrorText(EiDbBundle.message("common.write.failed", e.getMessage()));
      return;
    }
    PropertiesComponent.getInstance(project).setValue(Targets.KEY_BACKEND, (String) backendBox.getSelectedItem());
    super.doOKAction();
    Targets.open(project, path);
    Notify.info(project, EiDbBundle.message(exists ? "common.file.overwritten" : "common.file.created", roots.rel(path)));
  }
}
