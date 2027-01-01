package ei.db.ai.ide;

import com.intellij.ide.actions.RevealFileAction;
import com.intellij.ide.util.PropertiesComponent;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.ModalityState;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.openapi.ui.Messages;
import com.intellij.ui.ColoredListCellRenderer;
import com.intellij.ui.DoubleClickListener;
import com.intellij.ui.ScrollPaneFactory;
import com.intellij.ui.SimpleTextAttributes;
import com.intellij.ui.TreeUIHelper;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.JBList;
import com.intellij.util.io.TrashBin;
import com.intellij.util.text.DateFormatUtil;
import com.intellij.util.ui.JBUI;
import com.intellij.util.ui.NamedColorUtil;
import ei.db.EiDbBundle;
import ei.db.ai.AiChat;
import ei.db.ai.AiCuts;
import ei.db.ai.AiEngine;
import ei.db.ai.AiMd;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.*;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.awt.event.MouseEvent;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** AI 대화의 정리(md)를 두는 폴더와, 모아 둔 정리나 지난 대화를 보고 열고 지우는 창. */
final class AiMdFiles extends DialogWrapper {
  /** 폴더를 적어 두는 이름. IDE 의 것은 공통, 프로젝트의 것은 그 프로젝트에만. */
  private static final String KEY = "ei.db.ai.md";
  private static final String FOLDER = "정리";

  /** 정리를 둘 폴더: 이 프로젝트의 것, 없으면 공통. */
  static Path dir(Project project) {
    Path own = path(PropertiesComponent.getInstance(project).getValue(KEY));
    return own != null ? own : common();
  }

  static Path common() {
    Path own = path(PropertiesComponent.getInstance().getValue(KEY));
    return own != null ? own : usual();
  }

  static Path usual() { return AiEngine.stateDir().resolve(FOLDER); }

  /** 이 프로젝트만의 폴더를 정했는가. */
  static boolean chosen(Project project) { return path(PropertiesComponent.getInstance(project).getValue(KEY)) != null; }

  /** dir 이 null 이면 공통 폴더로 돌린다. */
  static void choose(Project project, @Nullable Path dir) { PropertiesComponent.getInstance(project).setValue(KEY, dir == null ? null : dir.toString()); }

  /** dir 이 null 이거나 기본 폴더면 기본으로 돌린다. */
  static void chooseCommon(@Nullable Path dir) { PropertiesComponent.getInstance().setValue(KEY, dir == null || dir.equals(usual()) ? null : dir.toString()); }

  /** 전체 경로로 읽히는 글만. 아니면 null. */
  static @Nullable Path path(@Nullable String text) {
    if (text == null || text.isBlank()) return null;
    try {
      Path p = Path.of(text.strip());
      if (p.isAbsolute()) return p;
    }
    catch (InvalidPathException e) {
      // 아래에서 적는다.
    }
    AiCuts.note("정리 폴더", "쓸 수 없는 경로라 쓰지 않음: " + text);
    return null;
  }

  /** 없으면 만들어 보고, 파일을 쓸 수 있는 폴더인지 본다. */
  static boolean writable(Path dir) {
    try {
      Files.createDirectories(dir);
      Files.delete(Files.createTempFile(dir, "moa", ".tmp"));
      return true;
    }
    catch (IOException | RuntimeException e) {
      return false;
    }
  }

  /** 폴더에 있는 것들, 새것부터. */
  interface Finder { List<AiMd.Saved> list(Path dir) throws IOException; }

  private final Path dir;
  private final Finder finder;
  private final DefaultListModel<AiMd.Saved> model = new DefaultListModel<>();
  private final JBList<AiMd.Saved> list = new JBList<>(model);
  private final Action delete = new DialogWrapperAction(EiDbBundle.message("ai.md.list.delete")) {
    @Override protected void doAction(ActionEvent e) { delete(); }
  };

  AiMdFiles(Project project, String title, Path dir, Finder finder) {
    super(project, true);
    this.dir = dir;
    this.finder = finder;
    setTitle(title);
    setOKButtonText(EiDbBundle.message("ai.md.list.open"));
    setCancelButtonText(EiDbBundle.message("ai.code.close"));
    init();
    list.addListSelectionListener(e -> update());
    update();
    load();
  }

  /** 고른 파일. 고르지 않았으면 null. */
  @Nullable Path chosen() { return list.getSelectedValue() == null ? null : list.getSelectedValue().file(); }

  private void update() {
    setOKActionEnabled(list.getSelectedIndices().length == 1);
    delete.setEnabled(!list.isSelectionEmpty());
  }

  private void load() {
    list.setPaintBusy(true);
    ApplicationManager.getApplication().executeOnPooledThread(() -> {
      List<AiMd.Saved> all = new ArrayList<>();
      String failed = null;
      try {
        all = finder.list(dir);
      }
      catch (IOException | RuntimeException e) {
        failed = AiChat.why(e);
      }
      List<AiMd.Saved> found = all;
      String why = failed;
      ApplicationManager.getApplication().invokeLater(() -> {
        list.setPaintBusy(false);
        model.clear();
        model.addAll(found);
        if (why != null) setErrorText(EiDbBundle.message("ai.md.list.failed", dir.toString(), why));
        if (!found.isEmpty()) list.setSelectedIndex(0);
      }, ModalityState.any(), x -> isDisposed());
    });
  }

  @Override
  protected JComponent createCenterPanel() {
    list.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
    list.getEmptyText().setText(EiDbBundle.message("ai.md.list.empty"));
    list.setCellRenderer(new ColoredListCellRenderer<>() {
      @Override
      protected void customizeCellRenderer(@NotNull JList<? extends AiMd.Saved> l, AiMd.Saved s, int index, boolean selected, boolean focused) {
        append(DateFormatUtil.formatDateTime(s.modified()) + "   ", SimpleTextAttributes.GRAYED_ATTRIBUTES);
        append(s.title());
        // 제목이 같은 것끼리는 파일 이름으로 가린다.
        int same = 0;
        for (int k = 0; k < l.getModel().getSize(); k++) if (l.getModel().getElementAt(k).title().equals(s.title())) same++;
        if (same > 1) append("   " + s.file().getFileName(), SimpleTextAttributes.GRAYED_ATTRIBUTES);
        setToolTipText(s.file().getFileName().toString());
      }
    });
    TreeUIHelper.getInstance().installListSpeedSearch(list, AiMd.Saved::title);
    new DoubleClickListener() {
      @Override
      protected boolean onDoubleClick(@NotNull MouseEvent e) {
        int at = list.locationToIndex(e.getPoint());
        if (at < 0 || !list.getCellBounds(at, at).contains(e.getPoint())) return false;
        list.setSelectedIndex(at);
        doOKAction();
        return true;
      }
    }.installOn(list);
    list.getInputMap().put(KeyStroke.getKeyStroke("DELETE"), "ai.md.delete");
    list.getActionMap().put("ai.md.delete", new AbstractAction() {
      @Override public void actionPerformed(ActionEvent e) { if (!list.isSelectionEmpty()) delete(); }
    });
    JBLabel where = new JBLabel(dir.toString());
    where.setForeground(NamedColorUtil.getInactiveTextColor());
    JPanel p = new JPanel(new BorderLayout(0, JBUI.scale(6)));
    p.add(where, BorderLayout.NORTH);
    p.add(ScrollPaneFactory.createScrollPane(list), BorderLayout.CENTER);
    p.setPreferredSize(JBUI.size(640, 420));
    return p;
  }

  @Override public JComponent getPreferredFocusedComponent() { return list; }
  @Override protected String getDimensionServiceKey() { return "ei.db.ai.md.list"; }

  @Override
  protected Action @NotNull [] createLeftSideActions() {
    return new Action[] {delete, new DialogWrapperAction(EiDbBundle.message("ai.md.list.folder")) {
      @Override
      protected void doAction(ActionEvent e) {
        if (Files.isDirectory(dir)) RevealFileAction.openDirectory(dir);
        else setErrorText(EiDbBundle.message("ai.md.list.none", dir.toString()));
      }
    }};
  }

  /** 고른 것들을 휴지통으로 보낸다. 보내지 못한 것은 지우지 않고 알린다. */
  private void delete() {
    List<AiMd.Saved> picked = list.getSelectedValuesList();
    if (Messages.showYesNoDialog(getContentPane(), EiDbBundle.message("ai.md.list.delete.ask", picked.size(), picked.get(0).title()), EiDbBundle.message("ai.md.list.delete"), Messages.getQuestionIcon()) != Messages.YES) return;
    List<String> failed = new ArrayList<>();
    for (AiMd.Saved s : picked) {
      try {
        if (Files.exists(s.file())) {
          if (!TrashBin.isSupported()) throw new IOException(EiDbBundle.message("ai.md.list.trash"));
          TrashBin.moveToTrash(s.file());
        }
        model.removeElement(s);
      }
      catch (IOException | RuntimeException e) {
        failed.add(s.file().getFileName() + ": " + AiChat.why(e));
      }
    }
    setErrorText(failed.isEmpty() ? null : EiDbBundle.message("ai.md.list.delete.failed", String.join("\n", failed)));
  }
}
