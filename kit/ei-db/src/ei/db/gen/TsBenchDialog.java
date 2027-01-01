package ei.db.gen;

import com.intellij.ide.highlighter.JavaFileType;
import com.intellij.ide.util.PackageChooserDialog;
import com.intellij.ide.util.PropertiesComponent;
import com.intellij.ide.util.TreeClassChooser;
import com.intellij.ide.util.TreeClassChooserFactory;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.ModalityState;
import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.application.WriteIntentReadAction;
import com.intellij.openapi.command.WriteCommandAction;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.editor.event.DocumentEvent;
import com.intellij.openapi.editor.event.DocumentListener;
import com.intellij.openapi.fileChooser.FileChooserDescriptorFactory;
import com.intellij.openapi.fileChooser.FileChooserFactory;
import com.intellij.openapi.fileChooser.FileSaverDescriptor;
import com.intellij.openapi.fileEditor.FileDocumentManager;
import com.intellij.openapi.fileEditor.FileEditorManager;
import com.intellij.openapi.ide.CopyPasteManager;
import com.intellij.openapi.progress.ProcessCanceledException;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.project.ProjectUtil;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.openapi.ui.Messages;
import com.intellij.openapi.ui.TextFieldWithBrowseButton;
import com.intellij.openapi.vfs.LocalFileSystem;
import com.intellij.openapi.vfs.ReadonlyStatusHandler;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.openapi.vfs.VirtualFileWrapper;
import com.intellij.testFramework.LightVirtualFile;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiDirectory;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiPackage;
import com.intellij.psi.search.GlobalSearchScope;
import com.intellij.ui.EditorTextField;
import com.intellij.ui.ScrollPaneFactory;
import com.intellij.ui.components.JBCheckBox;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.JBList;
import com.intellij.ui.components.JBRadioButton;
import com.intellij.ui.components.JBTabbedPane;
import com.intellij.ui.components.JBTextField;
import com.intellij.ui.table.JBTable;
import com.intellij.util.concurrency.AppExecutorUtil;
import com.intellij.util.ui.FormBuilder;
import com.intellij.util.ui.JBUI;
import com.intellij.util.ui.UIUtil;
import com.intellij.util.ui.WrapLayout;
import ei.db.ai.AiPrompt;
import ei.db.ai.ide.AiAvailability;
import ei.db.ai.ide.AiIde;
import ei.db.ts.JavaDtoParser;
import ei.db.ts.TsAi;
import ei.db.ts.TsExamples;
import ei.db.ts.TsFile;
import ei.db.ts.TsGen;
import ei.db.ts.TsModel.Cls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.AbstractAction;
import javax.swing.Action;
import javax.swing.ButtonGroup;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.ListSelectionModel;
import javax.swing.table.DefaultTableModel;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.datatransfer.StringSelection;
import java.awt.event.ActionEvent;
import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CancellationException;

/**
 * 「Java → TS 타입 만들기」: 자바 ViewModel · Request(DTO) 클래스로 TypeScript interface 를 만든다. 고른 프로젝트 클래스 · 붙여 넣은 자바 글 · 예제가 왼쪽,
 * 만든 TS 와 「기존 TS 와 견주기」 가 오른쪽. 바꾸는 규칙은 TsGen, 자바 읽기는 TsRead(PSI) · JavaDtoParser(붙여 넣은 글), .ts 파일 다루기는 TsFile.
 */
public final class TsBenchDialog extends DialogWrapper {
  private static final double FIRST_SIZE = 0.72;
  private static final float SPLIT = 0.42f;
  private static final String DIMENSION_KEY = "ei.db.TsBench";
  private static final String KEY = "ei.db.ts.";
  private static final String DETAILS_KEY = KEY + "details";
  private static final String COMPARE_KEY = KEY + "compareFile";
  private static final String PASTE_FILE_NAME = "TS 작업대.java";
  private static final String TS_EXTENSION = "ts";
  private static final String NEW_FILE_NAME = "types.ts";
  /** 패키지째 넣을 때 클래스 수 한도(TsRead 가 한 번에 읽는 한도와 같다). */
  private static final int PACKAGE_LIMIT = TsRead.MAX_CLASSES;
  /** 확인 창에 이름을 늘어놓는 수. 넘으면 「외 N개」. */
  private static final int NAMES_IN_CONFIRM = 15;

  private static final int CLASSES_TAB = 0;
  private static final int EXAMPLES_TAB = 2;
  private static final int COMPARE_TAB = 1;

  private final Project project;
  private final boolean ai;
  private final DefaultListModel<String> classNames = new DefaultListModel<>();
  private final JBList<String> classList = new JBList<>(classNames);
  private final EditorTextField paste;
  private final ExampleTree<TsExamples.Example> examples = new ExampleTree<>("찾기 (예: 날짜, 상속, 페이징, enum)", "찾는 예제가 없습니다", e -> useExample(e));
  private final JBCheckBox details = new JBCheckBox("만드는 방식 바꾸기");
  private final JBTabbedPane left = new JBTabbedPane();
  private final JBTabbedPane right = new JBTabbedPane();
  private Preview preview;
  private final JBLabel status = new JBLabel();

  private final JBRadioButton optAll = new JBRadioButton("모두 ?");
  private final JBRadioButton optValidation = new JBRadioButton("검증 주석(@NotNull 등) 없는 필드만 ?");
  private final JBRadioButton optNone = new JBRadioButton("? 안 붙임");
  private final JBCheckBox nullable = new JBCheckBox("꼭 있는 필드 말고는 | null");
  private final JBCheckBox dateUnion = new JBCheckBox("날짜를 string | number");
  private final JBCheckBox decimalString = new JBCheckBox("BigDecimal 을 string");
  private final JBCheckBox genericArray = new JBCheckBox("Array<X> 형식");
  private final JBCheckBox enumString = new JBCheckBox("enum 을 그냥 string");
  private final JBRadioButton parentExtends = new JBRadioButton("extends 로 잇기");
  private final JBRadioButton parentFlatten = new JBRadioButton("부모 필드를 풀어 넣기");
  private final JBRadioButton commentTrailing = new JBRadioButton("줄 끝 // 설명");
  private final JBRadioButton commentAbove = new JBRadioButton("윗줄 /** 설명 */");
  private final JBRadioButton commentNone = new JBRadioButton("설명 안 씀");
  private final JBCheckBox export = new JBCheckBox("export 붙이기", true);
  private final JBTextField strip = new JBTextField();

  private final TextFieldWithBrowseButton compareFile = new TextFieldWithBrowseButton();
  private final JBLabel compareSummary = new JBLabel();
  private final DefaultTableModel compareModel = new DefaultTableModel(
      new Object[]{"인터페이스", "다른 점", "자바 필드", "자바 타입", "TS 프로퍼티", "TS 타입"}, 0) {
    @Override
    public boolean isCellEditable(int row, int column) { return false; }
  };

  /** 지금 읽은 클래스들(AI 설명을 넣기 전). */
  private List<Cls> model = List.of();
  private String parseError;
  private boolean cut;
  /** 고른 것 가운데 컨트롤러 · 서비스 · 매퍼라 뺀 클래스 이름. */
  private List<String> beans = List.of();
  private TsGen.Output output;
  /** AI 가 채운 설명: 클래스 이름.JSON 이름 → 설명. 다시 읽어도 빈 자리에 다시 넣는다. */
  private final Map<String, String> aiComments = new HashMap<>();
  /** AI 가 찾은 이름 짝: 인터페이스.자바 필드 → TS 속성. */
  private final Map<String, String> aiRenames = new HashMap<>();
  private List<TsFile.Row> rows;
  /** 클래스 읽기 차례 번호. 늦게 끝난 옛 읽기의 결과는 버린다. */
  private int generation;

  /** classes 는 처음에 넣을 클래스 전체 이름(없으면 예제 탭으로 연다). */
  public static void open(Project project, List<String> classes) {
    new TsBenchDialog(project, classes).show();
  }

  private TsBenchDialog(Project project, List<String> classes) {
    super(project, null, true, IdeModalityType.MODELESS);
    this.project = project;
    this.ai = AiAvailability.usable();
    // 문서를 .java 메모리 파일에 붙여 자바 색을 입힌다(프로젝트 밖이라 오류 표시는 하지 않는다).
    LightVirtualFile javaFile = new LightVirtualFile(PASTE_FILE_NAME, JavaFileType.INSTANCE, "");
    this.paste = new EditorTextField(FileDocumentManager.getInstance().getDocument(javaFile), project, JavaFileType.INSTANCE, false, false) {
      @Override
      protected @NotNull com.intellij.openapi.editor.ex.EditorEx createEditor() {
        com.intellij.openapi.editor.ex.EditorEx e = super.createEditor();
        e.setVerticalScrollbarVisible(true);
        e.setHorizontalScrollbarVisible(true);
        e.getSettings().setLineNumbersShown(true);
        return e;
      }
    };
    this.paste.setFontInheritedFromLAF(false);
    for (String c : classes) classNames.addElement(c);
    setTitle("Java → TS 타입 만들기");
    setModal(false);
    getCancelAction().putValue(Action.NAME, "닫기");
    init();
    restoreOptions();
    left.setSelectedIndex(classes.isEmpty() ? EXAMPLES_TAB : CLASSES_TAB);
    if (classes.isEmpty()) examples.selectFirst();
    refresh();
  }

  @Override
  public @Nullable JComponent getPreferredFocusedComponent() { return left.getSelectedIndex() == EXAMPLES_TAB ? examples.searchField() : null; }

  @Override
  protected @Nullable String getDimensionServiceKey() { return DIMENSION_KEY; }

  @Override
  public Dimension getInitialSize() { return Ui.firstSize(FIRST_SIZE, FIRST_SIZE); }

  @Override
  protected Action @NotNull [] createLeftSideActions() {
    List<Action> r = new ArrayList<>();
    r.add(action("복사", this::copy));
    r.add(action("파일에 넣기…", this::writeFile));
    if (ai) r.add(action("AI 로 빈 설명 채우기", this::aiComments));
    return r.toArray(new Action[0]);
  }

  @Override
  protected Action @NotNull [] createActions() { return new Action[]{getCancelAction()}; }

  @Override
  protected JButton createJButtonForAction(Action action) {
    JButton b = super.createJButtonForAction(action);
    if ("복사".equals(action.getValue(Action.NAME))) b.putClientProperty(com.intellij.ide.ui.laf.darcula.ui.DarculaButtonUI.DEFAULT_STYLE_KEY, true);
    return b;
  }

  @Override
  protected @NotNull JComponent createCenterPanel() {
    preview = new Preview(project, TS_EXTENSION, getDisposable());

    // 왼쪽: 고른 클래스 · 자바 붙여 넣기 · 예제
    classList.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
    classList.getEmptyText().setText("「클래스 추가」 · 「패키지 추가」로 자바 클래스를 고르세요");
    JPanel classButtons = new JPanel(new WrapLayout(FlowLayout.LEFT, JBUI.scale(6), JBUI.scale(4)));
    classButtons.add(button("클래스 추가…", this::addClass));
    classButtons.add(button("패키지 추가…", this::addPackage));
    classButtons.add(button("빼기", this::removeSelected));
    classButtons.add(button("모두 빼기", () -> {
      classNames.clear();
      refresh();
    }));
    classButtons.setBorder(JBUI.Borders.empty(2));
    JPanel classPanel = new JPanel(new BorderLayout());
    classPanel.add(classButtons, BorderLayout.NORTH);
    classPanel.add(ScrollPaneFactory.createScrollPane(classList, true), BorderLayout.CENTER);

    paste.setFont(Ui.mono());
    paste.setPlaceholder("자바 클래스 코드를 붙여 넣으세요(여러 클래스 · 안쪽 static 클래스 · record · enum 모두 됩니다)");
    paste.addDocumentListener(new DocumentListener() {
      @Override
      public void documentChanged(@NotNull DocumentEvent event) {
        if (left.getSelectedIndex() != CLASSES_TAB) refresh();
      }
    });

    List<ExampleTree.Row<TsExamples.Example>> exampleRows = new ArrayList<>();
    for (TsExamples.Example e : TsExamples.load()) exampleRows.add(new ExampleTree.Row<>(e, e.group(), e.title(), "", e.desc(), e.code(), false));
    examples.setRows(exampleRows);

    left.setTabComponentInsets(JBUI.emptyInsets());
    left.addTab("고른 클래스", classPanel);
    left.addTab("자바 붙여 넣기", paste);
    left.addTab("예제 (" + exampleRows.size() + ")", examples);
    left.addChangeListener(e -> refresh());

    // 오른쪽: 만든 TS · 기존 TS 와 견주기
    right.setTabComponentInsets(JBUI.emptyInsets());
    right.addTab("TS", preview.component());
    right.addTab("기존 TS 와 비교", comparePanel());

    JPanel root = new JPanel(new BorderLayout(0, JBUI.scale(8)));
    root.add(optionsPanel(), BorderLayout.NORTH);
    root.add(Ui.split("tsbench", SPLIT, padded(left, JBUI.Borders.emptyRight(10)), padded(right, JBUI.Borders.emptyLeft(10))), BorderLayout.CENTER);
    status.setAllowAutoWrapping(true);
    root.add(status, BorderLayout.SOUTH);
    return root;
  }

  private JComponent optionsPanel() {
    group(optAll, optValidation, optNone);
    group(parentExtends, parentFlatten);
    group(commentTrailing, commentAbove, commentNone);
    optValidation.setToolTipText("@NotNull · @NotBlank · @NotEmpty · @Schema(required) 가 붙은 필드는 ? 없이 씁니다.");
    nullable.setToolTipText("꼭 있는 필드(검증 주석)가 아니면 타입 뒤에 | null 을 붙입니다.");
    dateUnion.setToolTipText("LocalDate · LocalDateTime · Date 를 string | number 로 씁니다(기본은 string, 스프링 부트 기본 JSON 은 ISO 문자열).");
    decimalString.setToolTipText("BigDecimal · BigInteger 를 문자열로 받는 화면이면 고릅니다.");
    enumString.setToolTipText("enum 을 'A' | 'B' 문자열 유니언 type 대신 string 으로 씁니다.");
    parentFlatten.setToolTipText("부모 클래스 필드를 자식 interface 안에 함께 씁니다(부모 interface 는 따로 사용처가 있을 때만 남습니다).");
    strip.getEmptyText().setText("예: ViewModel, Request  (쉼표로 나눔, 비우면 자바 이름 그대로)");
    for (JComponent c : List.of(optAll, optValidation, optNone, nullable, dateUnion, decimalString, genericArray, enumString,
                                parentExtends, parentFlatten, commentTrailing, commentAbove, commentNone, export)) {
      if (c instanceof javax.swing.AbstractButton b) b.addActionListener(e -> optionsChanged());
    }
    Ui.onChange(strip, this::optionsChanged);
    JPanel p = FormBuilder.createFormBuilder()
        .addLabeledComponent("빠질 수 있는 필드", flow(optAll, optValidation, optNone, nullable))
        .addLabeledComponent("타입", flow(dateUnion, decimalString, genericArray, enumString))
        .addLabeledComponent("부모 클래스", flow(parentExtends, parentFlatten))
        .addLabeledComponent("설명", flow(commentTrailing, commentAbove, commentNone, export))
        .addLabeledComponent("이름 끝 떼기", strip)
        .getPanel();
    details.setSelected(PropertiesComponent.getInstance().getBoolean(DETAILS_KEY, false));
    details.setToolTipText("? · | null · 날짜 · BigDecimal · enum · 부모 클래스 · 설명 · 이름 끝");
    details.addActionListener(e -> {
      PropertiesComponent.getInstance().setValue(DETAILS_KEY, details.isSelected(), false);
      p.setVisible(details.isSelected());
    });
    p.setVisible(details.isSelected());
    p.setBorder(JBUI.Borders.emptyTop(4));
    JPanel panel = new JPanel(new BorderLayout());
    panel.add(details, BorderLayout.NORTH);
    panel.add(p, BorderLayout.CENTER);
    return panel;
  }

  private void useExample(TsExamples.Example e) { paste.setText(e.code()); }

  private JComponent comparePanel() {
    compareFile.addBrowseFolderListener(project, FileChooserDescriptorFactory.createSingleFileDescriptor(TS_EXTENSION)
        .withTitle("비교할 .ts 파일").withDescription("프런트 리포지토리에서 손으로 적어 둔 interface 가 있는 .ts 파일을 고르세요"));
    compareFile.setText(PropertiesComponent.getInstance(project).getValue(COMPARE_KEY, ""));
    JPanel buttons = new JPanel(new WrapLayout(FlowLayout.LEFT, JBUI.scale(6), JBUI.scale(4)));
    buttons.add(button("비교", this::compare));
    if (ai) buttons.add(button("AI 로 이름만 바뀐 필드 찾기", this::aiRenames));
    compareSummary.setAllowAutoWrapping(true);
    JPanel top = FormBuilder.createFormBuilder()
        .addLabeledComponent(".ts 파일", compareFile)
        .addComponent(buttons)
        .addComponent(compareSummary)
        .getPanel();
    top.setBorder(JBUI.Borders.empty(8, 8, 6, 8));
    JBTable table = new JBTable(compareModel);
    table.getEmptyText().setText("파일을 고르고 「비교」를 누르면 빠진 필드 · 타입이 다른 필드가 나옵니다");
    Ui.rememberColumns(table, "tscompare");
    JPanel p = new JPanel(new BorderLayout());
    p.add(top, BorderLayout.NORTH);
    p.add(ScrollPaneFactory.createScrollPane(table, true), BorderLayout.CENTER);
    return p;
  }

  // ---- 읽기 · 만들기 ----

  /** 왼쪽 탭에 맞춰 자바를 다시 읽고 TS 를 다시 만든다. */
  private void refresh() {
    if (preview == null) return;
    generation++;
    if (left.getSelectedIndex() != CLASSES_TAB) {
      try {
        model = paste.getText().isBlank() ? List.of() : JavaDtoParser.parse(paste.getText());
        parseError = null;
      } catch (JavaDtoParser.ParseError e) {
        model = List.of();
        parseError = e.getMessage();
      }
      cut = false;
      beans = List.of();
      render();
      return;
    }
    parseError = null;
    List<String> names = new ArrayList<>();
    for (int k = 0; k < classNames.size(); k++) names.add(classNames.get(k));
    if (names.isEmpty()) {
      model = List.of();
      cut = false;
      beans = List.of();
      render();
      return;
    }
    int gen = generation;
    setStatus("자바 클래스를 읽는 중…(인덱싱 중이면 끝난 뒤에 나옵니다)", false);
    ReadAction.nonBlocking(() -> TsRead.read(project, names))
        .inSmartMode(project)
        .expireWith(getDisposable())
        .finishOnUiThread(ModalityState.any(), r -> {
          if (gen != generation) return;
          model = r.classes();
          cut = r.cut();
          beans = r.beans();
          render();
        })
        .submit(AppExecutorUtil.getAppExecutorService())
        .onError(e -> {
          if (e instanceof CancellationException || e instanceof ProcessCanceledException) return;
          ApplicationManager.getApplication().invokeLater(() -> {
            if (gen == generation) setStatus("자바 클래스를 읽지 못했습니다: " + e.getMessage(), true);
          }, ModalityState.any());
        });
  }

  private void optionsChanged() {
    saveOptions();
    render();
  }

  private void render() {
    if (preview == null) return;
    if (parseError != null) {
      output = null;
      preview.setText("// 자바 코드를 읽지 못했습니다.\n// " + parseError + "\n");
      setStatus("자바 코드를 읽지 못했습니다: " + parseError, true);
      if (rows != null) compareQuietly();
      return;
    }
    if (model.isEmpty()) {
      output = null;
      boolean classes = left.getSelectedIndex() == CLASSES_TAB;
      preview.setText(classes && !classNames.isEmpty()
                      ? "// 고른 클래스에서 필드가 있는 클래스를 찾지 못했습니다(인터페이스 · 컨트롤러 · 서비스 · 매퍼는 뺍니다).\n"
                      : "// 왼쪽에서 클래스를 고르거나, 자바 코드를 붙여 넣거나, 예제를 고르세요.\n");
      setStatus(beans.isEmpty() ? "" : "DTO 가 아니라 뺀 클래스(컨트롤러 · 서비스 · 매퍼): " + names(beans), false);
      if (rows != null) compareQuietly();
      return;
    }
    output = TsGen.render(TsAi.withComments(model, aiComments), options());
    preview.setText(output.text());
    int types = 0;
    for (TsGen.Iface d : output.decls()) if (d.alias() != null) types++;
    StringBuilder s = new StringBuilder("interface ").append(output.decls().size() - types).append("개");
    if (types > 0) s.append(" · type ").append(types).append("개");
    if (!output.unknown().isEmpty()) {
      s.append(" · 읽지 못해 any 로 둔 타입: ").append(names(output.unknown()));
      if (left.getSelectedIndex() != CLASSES_TAB) s.append(" (그 클래스도 같이 붙여 넣으세요)");
    }
    if (!beans.isEmpty()) s.append(" · DTO 가 아니라 뺀 클래스(컨트롤러 · 서비스 · 매퍼): ").append(names(beans));
    if (cut) s.append(" · 클래스가 많아 ").append(TsRead.MAX_CLASSES).append("개까지만 읽었습니다");
    setStatus(s.toString(), false);
    if (rows != null) compareQuietly();
  }

  private TsGen.Options options() {
    TsGen.Optional optional = optValidation.isSelected() ? TsGen.Optional.VALIDATION : optNone.isSelected() ? TsGen.Optional.NONE : TsGen.Optional.ALL;
    TsGen.CommentStyle comment = commentAbove.isSelected() ? TsGen.CommentStyle.ABOVE
                                 : commentNone.isSelected() ? TsGen.CommentStyle.NONE : TsGen.CommentStyle.TRAILING;
    List<String> suffixes = new ArrayList<>();
    for (String s : strip.getText().split(",")) if (!s.isBlank()) suffixes.add(s.strip());
    return new TsGen.Options(optional, nullable.isSelected(), dateUnion.isSelected(), decimalString.isSelected(), genericArray.isSelected(),
                             parentFlatten.isSelected(), enumString.isSelected(), comment, export.isSelected(), suffixes);
  }

  // ---- 클래스 고르기 ----

  private void addClass() {
    TreeClassChooser chooser = TreeClassChooserFactory.getInstance(project).createProjectScopeChooser("TS 로 만들 클래스");
    chooser.showDialog();
    PsiClass c = chooser.getSelected();
    if (c == null) return;
    String qn = ReadAction.compute(c::getQualifiedName);
    if (qn != null && !classNames.contains(qn)) classNames.addElement(qn);
    left.setSelectedIndex(CLASSES_TAB);
    refresh();
  }

  private void addPackage() {
    PackageChooserDialog chooser = new PackageChooserDialog("TS 로 만들 패키지(하위 패키지까지)", project);
    if (!chooser.showAndGet()) return;
    List<PsiPackage> packages = chooser.getSelectedPackages();
    if (packages.isEmpty()) return;
    List<String> found;
    try {
      found = ProgressManager.getInstance().runProcessWithProgressSynchronously(
          () -> ReadAction.compute(() -> {
            List<PsiElement> dirs = new ArrayList<>();
            for (PsiPackage p : packages) {
              for (PsiDirectory d : p.getDirectories(GlobalSearchScope.projectScope(project))) dirs.add(d);
            }
            return TsRead.collect(dirs, PACKAGE_LIMIT);
          }), "패키지의 클래스를 찾는 중", true, project);
    } catch (ProcessCanceledException e) {
      return;
    }
    if (found == null) return;
    Set<String> have = new LinkedHashSet<>();
    for (int k = 0; k < classNames.size(); k++) have.add(classNames.get(k));
    int added = 0;
    for (String qn : found) if (have.add(qn)) { classNames.addElement(qn); added++; }
    left.setSelectedIndex(CLASSES_TAB);
    refresh();
    if (added == 0) setStatus("더할 클래스가 없습니다(인터페이스 · 컨트롤러 · 서비스는 뺍니다).", false);
  }

  private void removeSelected() {
    List<String> picked = classList.getSelectedValuesList();
    for (String s : picked) classNames.removeElement(s);
    if (!picked.isEmpty()) refresh();
  }

  // ---- 복사 · 파일에 넣기 ----

  private void copy() {
    if (output == null) return;
    CopyPasteManager.getInstance().setContents(new StringSelection(output.text()));
    setStatus("복사했습니다.", false);
  }

  private void writeFile() {
    if (output == null) {
      setStatus("넣을 TS 가 없습니다.", true);
      return;
    }
    VirtualFile base = null;
    String compare = compareFile.getText().strip();
    if (!compare.isEmpty()) {
      VirtualFile f = LocalFileSystem.getInstance().findFileByPath(compare);
      if (f != null) base = f.getParent();
    }
    if (base == null) base = ProjectUtil.guessProjectDir(project);
    String name = !compare.isEmpty() && base != null ? new File(compare).getName() : NEW_FILE_NAME;
    VirtualFileWrapper target = FileChooserFactory.getInstance().createSaveFileDialog(
        new FileSaverDescriptor("TS 파일에 넣기", "고른 파일에 같은 이름 interface 가 있으면 새 코드로 바꾸고, 없는 것은 끝에 붙입니다", TS_EXTENSION), project)
        .save(base, name);
    if (target == null) return;
    VirtualFile file = target.getVirtualFile(true);
    Document doc = file == null ? null : FileDocumentManager.getInstance().getDocument(file);
    if (doc == null) {
      setStatus("파일을 열지 못했습니다: " + target.getFile().getPath(), true);
      return;
    }
    TsFile.MergeResult m = TsFile.merge(doc.getText(), output.text());
    if (m.text().equals(doc.getText())) {
      setStatus("바뀐 것이 없습니다: " + file.getName(), false);
      return;
    }
    if (ReadonlyStatusHandler.getInstance(project).ensureFilesWritable(List.of(file)).hasReadonlyFiles()) {
      setStatus("쓸 수 없는 파일입니다: " + file.getPath(), true);
      return;
    }
    if (!m.replaced().isEmpty()) {
      String msg = "이미 있는 " + m.replaced().size() + "개는 새 코드로 바꿔 씁니다: " + names(m.replaced()) + "\n"
                   + (m.added().isEmpty() ? "" : "새로 붙는 것 " + m.added().size() + "개: " + names(m.added()) + "\n")
                   + "\n넣을까요? (에디터에서 되돌리기로 되돌릴 수 있습니다)";
      if (Messages.showYesNoDialog(project, msg, "TS 파일에 넣기", "넣기", "취소", Messages.getQuestionIcon()) != Messages.YES) return;
    }
    WriteCommandAction.writeCommandAction(project).withName("TS 파일에 넣기").run(() -> doc.setText(m.text()));
    FileDocumentManager.getInstance().saveDocument(doc);
    FileEditorManager.getInstance(project).openFile(file, true);
    setStatus(file.getName() + " 에 넣었습니다: 바꿈 " + m.replaced().size() + "개 · 새로 붙임 " + m.added().size() + "개", false);
  }

  private static String names(List<String> list) {
    if (list.size() <= NAMES_IN_CONFIRM) return String.join(", ", list);
    return String.join(", ", list.subList(0, NAMES_IN_CONFIRM)) + " 외 " + (list.size() - NAMES_IN_CONFIRM) + "개";
  }

  // ---- 견주기 ----

  private void compare() {
    right.setSelectedIndex(COMPARE_TAB);
    String text = compareText();
    if (text == null) return;
    PropertiesComponent.getInstance(project).setValue(COMPARE_KEY, compareFile.getText().strip());
    showRows(TsAi.applyRenames(TsFile.compare(text, output.decls()), aiRenames));
  }

  /** 옵션 · 클래스가 바뀌면 이미 견준 결과를 다시 견준다(파일을 못 읽으면 결과를 비운다). */
  private void compareQuietly() {
    String path = compareFile.getText().strip();
    VirtualFile f = path.isEmpty() ? null : LocalFileSystem.getInstance().findFileByPath(path);
    Document doc = f == null ? null : FileDocumentManager.getInstance().getDocument(f);
    if (doc == null || output == null) {
      rows = null;
      compareModel.setRowCount(0);
      compareSummary.setText("");
      return;
    }
    showRows(TsAi.applyRenames(TsFile.compare(doc.getText(), output.decls()), aiRenames));
  }

  /** 견줄 파일 글. 없으면 알리고 null. */
  private String compareText() {
    if (output == null) {
      compareSummary.setText("먼저 왼쪽에서 자바를 고르세요.");
      return null;
    }
    String path = compareFile.getText().strip();
    if (path.isEmpty()) {
      compareSummary.setText(".ts 파일을 고르세요.");
      return null;
    }
    VirtualFile f = LocalFileSystem.getInstance().refreshAndFindFileByPath(path);
    Document doc = f == null || f.isDirectory() ? null : FileDocumentManager.getInstance().getDocument(f);
    if (doc == null) {
      compareSummary.setText("파일을 읽지 못했습니다: " + path);
      return null;
    }
    return doc.getText();
  }

  private void showRows(List<TsFile.Row> r) {
    rows = r;
    compareModel.setRowCount(0);
    Set<String> ifaces = new LinkedHashSet<>();
    for (TsFile.Row row : r) {
      ifaces.add(row.iface());
      compareModel.addRow(new Object[]{row.iface(), label(row.diff()), row.javaField(), row.javaType(), row.tsField(), row.tsType()});
    }
    compareSummary.setText(r.isEmpty() ? "자바와 TS 가 모두 같습니다." : "다른 곳 " + r.size() + "개 (interface " + ifaces.size() + "개)");
  }

  private static String label(TsFile.Diff d) {
    return switch (d) {
      case NO_INTERFACE -> "TS 에 interface 없음";
      case MISSING_IN_TS -> "TS 에 없는 필드";
      case MISSING_IN_JAVA -> "자바에 없는 프로퍼티";
      case TYPE -> "타입 다름";
      case NAME_CASE -> "이름 형식만 다름(대소문자 · _)";
      case RENAMED -> "이름만 바뀐 듯 (AI)";
    };
  }

  // ---- AI ----

  private void aiComments() {
    if (model.isEmpty()) {
      setStatus("먼저 왼쪽에서 자바를 고르세요.", true);
      return;
    }
    List<Cls> current = TsAi.withComments(model, aiComments);
    List<String> keys = TsAi.blankKeys(current, TsAi.COMMENT_BATCH);
    if (keys.isEmpty()) {
      setStatus("설명이 빈 필드가 없습니다.", false);
      return;
    }
    String answer = AiIde.askModalSmall(project, "AI 가 빈 설명을 채우는 중", TsAi.COMMENT_SYSTEM, TsAi.commentQuestion(current, keys));
    if (answer == null) return;
    int filled = 0;
    for (Map.Entry<String, String> e : AiPrompt.parseMap(answer).entrySet()) {
      if (keys.contains(e.getKey())) {
        aiComments.put(e.getKey(), e.getValue());
        filled++;
      }
    }
    render();
    int remaining = TsAi.blankKeys(TsAi.withComments(model, aiComments), Integer.MAX_VALUE).size();
    setStatus("AI 가 설명 " + filled + "개를 채웠습니다(AI 가 쓴 내용이니 한 번 보세요)."
              + (remaining > 0 ? " 남은 빈 설명 " + remaining + "개는 다시 누르면 이어서 채웁니다." : ""), false);
  }

  private void aiRenames() {
    if (rows == null) compare();
    if (rows == null) return;
    List<String> keys = TsAi.renameKeys(rows);
    if (keys.isEmpty()) {
      compareSummary.setText("매핑할 필드가 없습니다(TS 에 없는 필드와 자바에 없는 프로퍼티가 같은 interface 에 함께 있을 때만 찾습니다).");
      return;
    }
    String answer = AiIde.askModal(project, "AI 가 이름만 바뀐 필드를 찾는 중", TsAi.RENAME_SYSTEM, TsAi.renameQuestion(rows, keys));
    if (answer == null) return;
    for (Map.Entry<String, String> e : AiPrompt.parseMap(answer).entrySet()) {
      if (keys.contains(e.getKey())) aiRenames.put(e.getKey(), e.getValue());
    }
    compare();
  }

  // ---- 설정 기억 ----

  private void restoreOptions() {
    PropertiesComponent p = PropertiesComponent.getInstance();
    String optional = p.getValue(KEY + "optional", TsGen.Optional.ALL.name());
    optAll.setSelected(optional.equals(TsGen.Optional.ALL.name()));
    optValidation.setSelected(optional.equals(TsGen.Optional.VALIDATION.name()));
    optNone.setSelected(optional.equals(TsGen.Optional.NONE.name()));
    if (!optValidation.isSelected() && !optNone.isSelected()) optAll.setSelected(true);
    nullable.setSelected(p.getBoolean(KEY + "nullable", false));
    dateUnion.setSelected(p.getBoolean(KEY + "dateUnion", false));
    decimalString.setSelected(p.getBoolean(KEY + "decimalString", false));
    genericArray.setSelected(p.getBoolean(KEY + "genericArray", false));
    enumString.setSelected(p.getBoolean(KEY + "enumString", false));
    boolean flatten = p.getBoolean(KEY + "flatten", false);
    parentFlatten.setSelected(flatten);
    parentExtends.setSelected(!flatten);
    String comment = p.getValue(KEY + "comment", TsGen.CommentStyle.TRAILING.name());
    commentAbove.setSelected(comment.equals(TsGen.CommentStyle.ABOVE.name()));
    commentNone.setSelected(comment.equals(TsGen.CommentStyle.NONE.name()));
    commentTrailing.setSelected(!commentAbove.isSelected() && !commentNone.isSelected());
    export.setSelected(p.getBoolean(KEY + "export", true));
    strip.setText(p.getValue(KEY + "strip", ""));
  }

  private void saveOptions() {
    PropertiesComponent p = PropertiesComponent.getInstance();
    TsGen.Options o = options();
    p.setValue(KEY + "optional", o.optional().name());
    p.setValue(KEY + "nullable", o.nullable(), false);
    p.setValue(KEY + "dateUnion", o.dateUnion(), false);
    p.setValue(KEY + "decimalString", o.decimalString(), false);
    p.setValue(KEY + "genericArray", o.genericArray(), false);
    p.setValue(KEY + "enumString", o.enumString(), false);
    p.setValue(KEY + "flatten", o.flatten(), false);
    p.setValue(KEY + "comment", o.comment().name());
    p.setValue(KEY + "export", o.export(), true);
    p.setValue(KEY + "strip", strip.getText());
  }

  // ---- 작은 도구 ----

  private void setStatus(String text, boolean error) {
    status.setText(text);
    status.setForeground(error ? UIUtil.getErrorForeground() : UIUtil.getContextHelpForeground());
  }

  private static void group(JBRadioButton... buttons) {
    ButtonGroup g = new ButtonGroup();
    for (JBRadioButton b : buttons) g.add(b);
  }

  private static JPanel flow(JComponent... cs) {
    JPanel p = new JPanel(new WrapLayout(FlowLayout.LEFT, JBUI.scale(10), 0));
    for (JComponent c : cs) p.add(c);
    return p;
  }

  private static JComponent padded(JComponent c, javax.swing.border.Border border) {
    JPanel p = new JPanel(new BorderLayout());
    p.add(c, BorderLayout.CENTER);
    p.setBorder(border);
    return p;
  }

  private static JButton button(String text, Runnable r) {
    JButton b = new JButton(text);
    b.addActionListener(e -> WriteIntentReadAction.run(r));
    return b;
  }

  private static Action action(String name, Runnable r) {
    return new AbstractAction(name) {
      @Override
      public void actionPerformed(ActionEvent e) { WriteIntentReadAction.run(r); }
    };
  }
}
