package ei.db.ai.ide;

import com.intellij.icons.AllIcons;
import com.intellij.ide.util.PropertiesComponent;
import com.intellij.ide.util.TreeFileChooser;
import com.intellij.ide.util.TreeFileChooserFactory;
import com.intellij.openapi.fileEditor.FileEditorManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.Messages;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiFile;
import com.intellij.ui.DocumentAdapter;
import com.intellij.ui.JBColor;
import com.intellij.ui.components.ActionLink;
import com.intellij.ui.components.JBCheckBox;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.JBTextArea;
import com.intellij.ui.components.panels.NonOpaquePanel;
import com.intellij.util.ui.JBFont;
import com.intellij.util.ui.JBUI;
import com.intellij.util.ui.NamedColorUtil;
import com.intellij.util.ui.UIUtil;
import ei.db.EiDbBundle;
import ei.db.front.Plan;
import ei.db.mybatis.PlanRun;
import ei.db.mybatis.SourceFinder;
import ei.db.mybatis.SourceShare;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.*;
import java.awt.*;
import java.util.ArrayList;
import java.util.List;

/**
 * 대화에 놓이는 계획: 단계마다 파일 · 할 일을 고치거나 빼고, 실행해 바뀐 파일을 본다. 단계마다 AI 에게 보낸 소스를 보이고 빼거나 더할 수 있다.
 * 모두 화면 스레드에서 부른다.
 */
final class PlanCard extends NonOpaquePanel {
  /** 실행은 창이 한다(엔진 · 멈추기를 같이 쓴다). */
  interface Host {
    boolean busy();
    /** to 자리의 단계까지 남은 단계를 코드로 만든다. */
    void run(PlanCard card, int to);
    /** 파일에 적용했다. */
    void applied(PlanCard card, List<String> files);
    void grown();
  }

  private static final String STEPWISE_KEY = "ei.db.ai.plan.stepwise";
  private static final int GAP = 8;
  private static final int SMALL = 4;
  private static final int INDENT = 26;

  private final Project project;
  private final Host host;
  final PlanRun plan;
  /** 카드를 만들 때의 요청과 주고받은 말. */
  final String request;
  private final JBLabel title = new JBLabel();
  private final AiChip stepwise = AiChip.toggle(EiDbBundle.message("ai.plan.stepwise"), EiDbBundle.message("ai.plan.stepwise.tip"), PropertiesComponent.getInstance().getBoolean(STEPWISE_KEY));
  private final AiChip run = AiChip.button("", AllIcons.Actions.Execute, EiDbBundle.message("ai.plan.run.tip"), this::run);
  private final AiChip review = AiChip.button(EiDbBundle.message("ai.plan.review"), AllIcons.Actions.Diff, EiDbBundle.message("ai.plan.review.tip"), () -> review(null));
  private final JPanel list = new NonOpaquePanel(new AiTranscript.Stack(GAP));
  private final List<Row> rows = new ArrayList<>();
  private final JPanel more = new AiChip.Row(GAP);
  private final JBTextArea result = AiTranscript.plain("");
  private boolean live = true;
  private boolean running;
  /** 실행이 끝나면 바뀔 소스를 보일 단계. */
  private @Nullable PlanRun.Step look;

  PlanCard(Project project, List<PlanRun.Step> steps, List<String> questions, String request, Host host) {
    super(new AiTranscript.Stack(GAP));
    this.project = project;
    this.host = host;
    this.request = request;
    plan = new PlanRun(project, this::refresh);
    plan.steps.addAll(steps);
    title.setFont(JBFont.label().asBold());
    stepwise.addActionListener(e -> PropertiesComponent.getInstance().setValue(STEPWISE_KEY, stepwise.isSelected()));
    JPanel actions = new AiChip.Row(SMALL);
    actions.add(stepwise);
    actions.add(review);
    actions.add(run);
    JPanel head = new NonOpaquePanel(new BorderLayout(JBUI.scale(GAP), 0));
    head.add(title, BorderLayout.WEST);
    head.add(actions, BorderLayout.EAST);
    add(head);
    if (!questions.isEmpty()) add(gray(String.join("\n", questions)));
    add(list);
    more.add(link(EiDbBundle.message("ai.plan.add"), () -> addStep(false)));
    more.add(link(EiDbBundle.message("ai.plan.add.new"), () -> addStep(true)));
    add(more);
    result.setVisible(false);
    add(result);
    for (PlanRun.Step s : plan.steps) addRow(s);
    refresh();
  }

  private void addRow(PlanRun.Step s) {
    Row r = new Row(s);
    rows.add(r);
    list.add(r);
  }

  private static ActionLink link(String text, Runnable run) {
    ActionLink l = new ActionLink(text);
    l.addActionListener(e -> run.run());
    return l;
  }

  private static JBTextArea gray(String text) {
    JBTextArea a = AiTranscript.plain(text);
    a.setForeground(NamedColorUtil.getInactiveTextColor());
    return a;
  }

  boolean live() { return live; }

  /** 아직 실행하지 않은 단계가 있는, 고칠 수 있는 계획이다. */
  boolean waiting() { return live && !running && plan.next(0) >= 0; }

  /** 새 계획이 나왔거나 새 대화를 시작했다. 더는 실행하지 않는다. 바뀐 파일은 계속 볼 수 있다. */
  void retire() {
    live = false;
    refresh();
  }

  /** 남은 단계를 실행한다. 못 하는 단계가 있으면 알린다. */
  void run() { run(stepwise.isSelected() ? plan.next(0) : plan.steps.size() - 1); }

  /** to 자리의 단계까지 실행한다. */
  private void run(int to) {
    if (!live || host.busy()) return;
    for (PlanRun.Step s : plan.steps.subList(0, to + 1)) {
      if (s.on && s.state == PlanRun.State.READY && !s.ready()) {
        show(EiDbBundle.message("ai.plan.pick", s.path), true);
        return;
      }
    }
    if (plan.next(0) < 0) {
      show(EiDbBundle.message("ai.plan.nothing"), true);
      return;
    }
    running = true;
    show("", false);
    host.run(this, to);
  }

  /** 단계 하나의 지금 소스와 바뀔 소스를 나란히 보인다. 아직 안 만들었으면 앞 단계부터 거기까지 만든다. */
  private void look(PlanRun.Step s) {
    if (s.state != PlanRun.State.READY) {
      if (!review(s)) show(EiDbBundle.message("ai.plan.nothing.made"), true);
      return;
    }
    look = s;
    run(plan.steps.indexOf(s));
    if (!running) look = null;
  }

  /** 실행이 끝났다. null 이면 시작하지 못했다. */
  void done(@Nullable PlanRun.Outcome o) {
    running = false;
    PlanRun.Step at = look;
    look = null;
    if (o != null) show(o.message(), o.bad());
    refresh();
    if (o == null || o.stopped()) return;
    if (at != null) {
      if (!review(at)) show(EiDbBundle.message("ai.plan.nothing.made"), true);
    }
    else if (plan.made()) review(null);
    else if (stepwise.isSelected() && plan.next(0) < 0 && o.message().isEmpty()) show(EiDbBundle.message("ai.plan.nothing.made"), true);
  }

  private boolean review(@Nullable PlanRun.Step at) {
    return plan.review(at, all -> {
      List<String> files = plan.appliedFiles();
      host.applied(this, files);
      // 단계마다 확인하는 중이면 적용한 뒤 다음 단계로 잇는다.
      if (all && live && stepwise.isSelected() && plan.next(0) >= 0 && !host.busy()) run();
    });
  }

  private void show(String text, boolean bad) {
    result.setText(text);
    result.setForeground(bad ? NamedColorUtil.getErrorForeground() : UIUtil.getLabelForeground());
    result.setVisible(!text.isEmpty());
    host.grown();
  }

  /** 단계의 상태를 다시 보인다. 글을 쓰는 중인 자리는 건드리지 않는다. */
  void refresh() {
    int on = 0;
    for (PlanRun.Step s : plan.steps) if (s.on) on++;
    title.setText(EiDbBundle.message("ai.plan.title", on));
    boolean free = live && !host.busy();
    boolean some = false;
    for (PlanRun.Step s : plan.steps) some |= s.on && s.state != PlanRun.State.READY;
    run.setText(EiDbBundle.message(some && !running ? "ai.plan.continue" : "ai.plan.run"));
    run.setVisible(live && plan.next(0) >= 0);
    run.setEnabled(free);
    stepwise.setVisible(live);
    review.setVisible(!running && (plan.made() || !plan.appliedFiles().isEmpty()));
    more.setVisible(free);
    if (running) show(plan.doing, false);
    for (Row r : rows) r.refresh(free);
    host.grown();
  }

  // ---------------------------------------------------------------- 고치기

  private @Nullable VirtualFile choose(String title, @Nullable VirtualFile now) {
    PsiFile psi = now == null || !now.isValid() ? null : com.intellij.psi.PsiManager.getInstance(project).findFile(now);
    TreeFileChooser c = TreeFileChooserFactory.getInstance(project).createFileChooser(title, psi, null, f -> f.getVirtualFile() != null && SourceFinder.source(f.getVirtualFile()));
    c.showDialog();
    return c.getSelectedFile() == null ? null : c.getSelectedFile().getVirtualFile();
  }

  private @Nullable String newPath(String now) {
    String p = Messages.showInputDialog(project, EiDbBundle.message("ai.plan.new.path"), EiDbBundle.message("ai.plan.add.new"), null, now, null);
    return p == null || p.isBlank() ? null : p.strip().replace('\\', '/');
  }

  private void addStep(boolean fresh) {
    PlanRun.Step s;
    if (fresh) {
      String path = newPath("");
      if (path == null) return;
      s = new PlanRun.Step(null, "", path, true, "", "");
    }
    else {
      VirtualFile f = choose(EiDbBundle.message("ai.plan.add"), null);
      if (f == null) return;
      s = new PlanRun.Step(f, "", SourceFinder.path(project, f), false, "", "");
    }
    plan.steps.add(s);
    addRow(s);
    refresh();
    rows.get(rows.size() - 1).edit();
  }

  /** 단계 하나. 접으면 체크 · 제목 · 파일 · 까닭 · 상태만, 펼치면 할 일과 보낸 소스까지. */
  private final class Row extends NonOpaquePanel {
    private final PlanRun.Step step;
    private final JBCheckBox on = new JBCheckBox();
    private final JBLabel name = new JBLabel();
    private final AiChip arrow = AiChip.button("", AllIcons.General.ArrowRight, EiDbBundle.message("ai.plan.open.tip"), this::toggle);
    private final AiChip look;
    private final AiChip write = AiChip.button("", AllIcons.Actions.EditSource, EiDbBundle.message("ai.plan.task.tip"), this::edit);
    private final ActionLink file = link("", () -> open());
    private final JBLabel dir = new JBLabel();
    private final JBLabel state = new JBLabel();
    private final AiChip pick = AiChip.button("", AllIcons.Actions.Edit, EiDbBundle.message("ai.plan.file.tip"), this::change);
    private final AiChip redo = AiChip.button("", AllIcons.Actions.Restart, EiDbBundle.message("ai.plan.redo.tip"), this::redo);
    private final JBTextArea task;
    private final AiTranscript.HtmlPane shown = new AiTranscript.HtmlPane();
    private final JComponent box;
    private boolean unfolded;
    private boolean editing;
    private final JBTextArea note = AiTranscript.plain("");
    private final ActionLink sent = link("", () -> sent());
    private final JPanel sources = new NonOpaquePanel(new AiTranscript.Stack(2));
    private String shownSources = "";
    private String shownTask = "";

    Row(PlanRun.Step step) {
      super(new AiTranscript.Stack(SMALL));
      this.step = step;
      look = AiChip.button(EiDbBundle.message("ai.plan.look"), AllIcons.Actions.Diff, EiDbBundle.message("ai.plan.look.tip"), () -> look(step));
      on.setOpaque(false);
      on.setSelected(step.on);
      on.setToolTipText(EiDbBundle.message("ai.plan.on.tip"));
      on.addActionListener(e -> {
        step.on = on.isSelected();
        // 만든 단계를 빼면 그 단계와 뒤의 결과도 다시 만든다.
        if (step.state != PlanRun.State.READY && step.state != PlanRun.State.APPLIED) plan.reset(plan.steps.indexOf(step));
        PlanCard.this.refresh();
      });
      dir.setForeground(NamedColorUtil.getInactiveTextColor());
      name.setFont(JBFont.label().asBold());
      name.addMouseListener(new java.awt.event.MouseAdapter() {
        @Override public void mouseClicked(java.awt.event.MouseEvent e) { toggle(); }
      });
      AiChip.Row head = new AiChip.Row(SMALL);
      head.yields(name);
      head.add(arrow);
      head.add(on);
      head.add(state);
      head.add(name);
      head.add(write);
      head.add(redo);
      add(head);
      AiChip.Row where = new AiChip.Row(SMALL);
      where.yields(dir);
      where.add(file);
      where.add(dir);
      where.add(pick);
      where.last(look);
      add(indent(where));
      if (!step.why.isBlank()) add(indent(gray(EiDbBundle.message("ai.plan.why", step.why))));
      add(indent(shown));

      task = new JBTextArea(step.task);
      task.setFont(JBFont.label());
      task.setLineWrap(true);
      task.setWrapStyleWord(true);
      task.setOpaque(false);
      task.setBorder(JBUI.Borders.empty(5, 8));
      task.getEmptyText().setText(EiDbBundle.message("ai.plan.task.hint"));
      task.getAccessibleContext().setAccessibleName(EiDbBundle.message("ai.plan.task.hint"));
      task.getDocument().addDocumentListener(new DocumentAdapter() {
        @Override
        protected void textChanged(@NotNull javax.swing.event.DocumentEvent e) {
          step.task = task.getText();
          host.grown();
        }
      });
      box = new AiChip.Box(new BorderLayout(), JBColor.lazy(UIUtil::getTextFieldBackground)) {
        @Override Color line() { return task.isFocusOwner() ? JBUI.CurrentTheme.Focus.focusColor() : JBColor.border(); }
      };
      task.addFocusListener(new java.awt.event.FocusAdapter() {
        @Override public void focusGained(java.awt.event.FocusEvent e) { box.repaint(); }
        @Override public void focusLost(java.awt.event.FocusEvent e) { box.repaint(); }
      });
      box.add(task, BorderLayout.CENTER);
      add(indent(box));
      add(indent(note));
      sources.setVisible(false);
      add(indent(AiTranscript.left(sent)));
      add(indent(sources));
    }

    private static JComponent indent(JComponent c) {
      JPanel p = new NonOpaquePanel(new AiTranscript.Stack(0)) {
        // 안의 것이 안 보이면 자리도 없앤다.
        @Override public boolean isVisible() { return super.isVisible() && c.isVisible(); }
      };
      p.setBorder(JBUI.Borders.emptyLeft(INDENT));
      p.add(c);
      return p;
    }

    private void toggle() {
      unfolded = !unfolded;
      editing = false;
      PlanCard.this.refresh();
    }

    /** 할 일을 글로 고친다. 다시 누르면 고친 것을 줄로 보인다. */
    private void edit() {
      editing = !editing;
      unfolded = true;
      PlanCard.this.refresh();
      if (editing) task.requestFocusInWindow();
    }

    void refresh(boolean free) {
      boolean mine = free && step.state != PlanRun.State.APPLIED;
      on.setEnabled(mine);
      on.setSelected(step.on);
      on.setText((plan.steps.indexOf(step) + 1) + ".");
      int slash = step.path.lastIndexOf('/');
      boolean missing = !step.ready();
      file.setText(slash < 0 ? step.path : step.path.substring(slash + 1));
      file.setEnabled(step.file != null && step.file.isValid());
      dir.setText(missing ? EiDbBundle.message("ai.plan.missing") : (step.fresh ? EiDbBundle.message("ai.plan.fresh") + "  " : "") + (slash < 0 ? "" : step.path.substring(0, slash)));
      dir.setForeground(missing ? NamedColorUtil.getErrorForeground() : NamedColorUtil.getInactiveTextColor());
      dir.setToolTipText(step.path);
      state.setIcon(switch (step.state) {
        case READY -> null;
        case WORKING -> com.intellij.ui.AnimatedIcon.Default.INSTANCE;
        case MADE -> AllIcons.General.InspectionsOK;
        case WARN -> AllIcons.General.Warning;
        case FAILED -> AllIcons.General.Error;
        case APPLIED -> AllIcons.Actions.Checked;
      });
      state.setVisible(state.getIcon() != null);
      // 제목이 없는 계획(옛 답 · 사용자가 더한 단계)은 할 일의 첫 줄을 보인다.
      String title = step.title.isBlank() ? step.task.strip().split("\n")[0].replaceFirst("^[-•]\\s+", "") : step.title;
      name.setText(title.isBlank() ? file.getText() : title);
      name.setToolTipText(name.getText());
      arrow.setIcon(unfolded ? AllIcons.General.ArrowDown : AllIcons.General.ArrowRight);
      write.setVisible(mine);
      if (!mine) editing = false;
      box.setVisible(unfolded && editing);
      shown.setVisible(unfolded && !editing && !step.task.isBlank());
      String html = AiTranscript.html(Plan.markdown(step.task));
      if (shown.isVisible() && !html.equals(shownTask)) shown.show(shownTask = html);
      look.setText(EiDbBundle.message(step.state == PlanRun.State.READY ? "ai.plan.look" : "ai.plan.look.made"));
      look.setVisible(step.on && (step.state == PlanRun.State.READY ? mine : !running && (step.state == PlanRun.State.MADE || step.state == PlanRun.State.WARN || step.state == PlanRun.State.APPLIED)));
      pick.setVisible(mine);
      redo.setVisible(free && plan.canRedo(step));
      task.setEditable(mine);
      if (!note.getText().equals(step.note)) note.setText(step.note);
      boolean bad = step.state == PlanRun.State.WARN || step.state == PlanRun.State.FAILED;
      note.setForeground(bad ? NamedColorUtil.getErrorForeground() : NamedColorUtil.getInactiveTextColor());
      note.setVisible(!step.note.isEmpty());
      sources(mine);
    }

    private void open() {
      if (step.file != null && step.file.isValid()) FileEditorManager.getInstance(project).openFile(step.file, true);
    }

    private void change() {
      if (step.fresh) {
        String p = newPath(step.path);
        if (p == null) return;
        step.path = p;
      }
      else {
        VirtualFile f = choose(EiDbBundle.message("ai.plan.file.tip"), step.file);
        if (f == null) return;
        step.file = f;
        step.path = SourceFinder.path(project, f);
      }
      if (step.state != PlanRun.State.READY) plan.reset(plan.steps.indexOf(step));
      PlanCard.this.show("", false);
      PlanCard.this.refresh();
    }

    private void redo() {
      plan.reset(plan.steps.indexOf(step));
      run();
    }

    /** 보낸 것이 없으면 바로 고르게 한다. */
    private void sent() {
      if (sent.getIcon() == null) addSource();
      else fold();
    }

    private void fold() {
      sources.setVisible(!sources.isVisible());
      sent.setIcon(sources.isVisible() ? AllIcons.General.ArrowDown : AllIcons.General.ArrowRight);
      host.grown();
    }

    /** 보낸 소스마다 빼는 버튼, 뺀 것은 다시 넣는 버튼, 아래에 「소스 더 보내기」. */
    private void sources(boolean mine) {
      String now = unfolded + "|" + mine + "|" + step.sent + step.removed + step.added;
      if (now.equals(shownSources)) return;
      shownSources = now;
      sources.removeAll();
      List<String> seen = new ArrayList<>();
      for (SourceShare.Sent s : step.sent) {
        if (s.path() != null) seen.add(s.path());
        if (s.path() == null || !step.removed.contains(s.path())) sources.add(source(s.label(), s.path(), false, mine));
      }
      for (String p : step.added) if (!seen.contains(p)) sources.add(source(p, p, false, mine));
      for (String p : step.removed) sources.add(source(p, p, true, mine));
      if (mine) sources.add(AiTranscript.left(link(EiDbBundle.message("ai.plan.source.add"), () -> addSource())));
      int n = sources.getComponentCount() - (mine ? 1 : 0) - step.removed.size();
      boolean none = n + step.removed.size() == 0;
      sent.setText(none ? EiDbBundle.message("ai.plan.source.add") : EiDbBundle.message("ai.plan.sources", n));
      sent.setIcon(none ? null : sources.isVisible() ? AllIcons.General.ArrowDown : AllIcons.General.ArrowRight);
      if (none) sources.setVisible(false);
      sent.setVisible(unfolded && (mine || n > 0));
      if (!unfolded) sources.setVisible(false);
      if (!none) sent.setIcon(sources.isVisible() ? AllIcons.General.ArrowDown : AllIcons.General.ArrowRight);
    }

    private JComponent source(String label, @Nullable String path, boolean removed, boolean mine) {
      JBLabel l = new JBLabel(removed ? EiDbBundle.message("ai.plan.source.removed", label) : label);
      l.setForeground(NamedColorUtil.getInactiveTextColor());
      l.setToolTipText(label);
      JPanel p = new AiChip.Row(SMALL);
      p.add(l);
      if (path == null || !mine) return p;
      p.add(AiChip.button("", removed ? AllIcons.General.Add : AllIcons.Actions.Close, EiDbBundle.message(removed ? "ai.plan.source.back" : "ai.plan.source.remove"), () -> {
        if (removed) step.removed.remove(path);
        else if (!step.added.remove(path)) step.removed.add(path);
        PlanCard.this.refresh();
      }));
      return p;
    }

    private void addSource() {
      VirtualFile f = choose(EiDbBundle.message("ai.plan.source.add"), step.file);
      if (f == null) return;
      String p = SourceFinder.path(project, f);
      step.removed.remove(p);
      step.added.add(p);
      PlanCard.this.refresh();
    }
  }
}
