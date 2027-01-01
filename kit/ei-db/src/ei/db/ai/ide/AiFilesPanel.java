package ei.db.ai.ide;

import com.intellij.icons.AllIcons;
import com.intellij.openapi.fileTypes.FileTypeManager;
import com.intellij.openapi.vcs.FileStatus;
import com.intellij.ui.components.ActionLink;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.panels.NonOpaquePanel;
import com.intellij.util.ui.JBFont;
import com.intellij.util.ui.JBUI;
import com.intellij.util.ui.NamedColorUtil;
import ei.db.EiDbBundle;
import ei.db.ai.AiTalks;
import ei.db.mybatis.AnswerFiles;

import javax.swing.*;
import java.awt.*;
import java.util.ArrayList;
import java.util.List;

/** 답이 고친 파일의 목록: 파일마다 바뀐 줄 수(누르면 Diff), 컴파일 결과, 고친 내용, 확인할 것, 「전부 적용」 · 「되돌리기」. */
final class AiFilesPanel extends AiChip.Box {
  private final AnswerFiles files;
  private final AiTalks.Made made;
  private final JBLabel title = new JBLabel();
  private final JPanel rows = new NonOpaquePanel(new AiTranscript.Stack(4));
  private final AiChip apply;
  private final AiChip keep;
  private final AiChip undo;

  /** made 의 files 는 지금 소스에 없어 목록에 넣지 못한 파일들이다. */
  AiFilesPanel(AnswerFiles files, AiTalks.Made made) {
    super(new AiTranscript.Stack(8), AiTranscript.mix(AiTranscript.CARD));
    setBorder(JBUI.Borders.empty(10, 12));
    this.files = files;
    this.made = made;
    apply = AiChip.primary(EiDbBundle.message("ai.files.apply"), () -> files.apply(false));
    keep = AiChip.outlined(EiDbBundle.message("ai.put.keep"), () -> files.apply(true));
    keep.setToolTipText(EiDbBundle.message("ai.put.keep.tip"));
    undo = AiChip.outlined(EiDbBundle.message("ai.files.undo"), files::undo);
    title.setFont(JBFont.label().asBold());
    add(title);
    add(rows);
    List<String> run = new ArrayList<>(made.errors());
    run.addAll(made.passed());
    run.addAll(made.untried());
    if (!made.errors().isEmpty()) add(AiTranscript.foldable(AllIcons.General.Warning, EiDbBundle.message("ai.files.errors", made.errors().size()), run));
    else if (made.tried()) add(AiTranscript.foldable(AllIcons.Actions.Checked, EiDbBundle.message("ai.files.compiled"), run));
    else if (!run.isEmpty()) add(AiTranscript.foldable(AllIcons.General.Information, EiDbBundle.message("ai.files.untried"), run));
    if (!made.notes().isEmpty()) add(AiTranscript.foldable(AllIcons.Actions.Edit, EiDbBundle.message("ai.files.notes"), List.of(String.join("\n", made.notes()).replace("`", ""))));
    List<String> check = new ArrayList<>(made.check());
    for (AiTalks.Edit e : made.files()) check.add(EiDbBundle.message("ai.talk.lost", e.path()));
    if (!check.isEmpty()) add(AiTranscript.foldable(AllIcons.General.Warning, EiDbBundle.message("ai.files.check", check.size()), check));
    JPanel buttons = new AiChip.Row(6);
    buttons.add(apply);
    buttons.add(keep);
    buttons.add(undo);
    add(buttons);
    refresh();
  }

  AnswerFiles files() { return files; }

  /** 지금 모습 그대로 대화와 같이 남길 것. */
  AiTalks.Made made() {
    List<AiTalks.Edit> all = files.edits();
    all.addAll(made.files());
    return new AiTalks.Made(all, made.at(), made.rest(), made.tried(), made.passed(), made.errors(), made.untried(), made.notes(), made.check());
  }

  /** 넣거나 되돌린 것을 다시 그린다. */
  void refresh() {
    rows.removeAll();
    for (AnswerFiles.Row r : files.rows()) {
      JPanel row = new AiChip.Row(6);
      if (r.outside()) row.add(new JBLabel(AllIcons.General.Warning));
      ActionLink name = new ActionLink(r.name());
      name.addActionListener(e -> files.diff(r.path()));
      name.setIcon(FileTypeManager.getInstance().getFileTypeByFileName(r.name()).getIcon());
      name.setToolTipText(r.shown());
      row.add(name);
      if (r.more() > 0) row.add(colored("+" + r.more(), FileStatus.ADDED.getColor()));
      if (r.less() > 0) row.add(colored("-" + r.less(), FileStatus.DELETED_FROM_FS.getColor()));
      String said = r.outside() ? "ai.files.out" : r.applied() ? "ai.files.applied" : r.fresh() ? "ai.files.new" : null;
      if (said != null) row.add(colored(EiDbBundle.message(said), NamedColorUtil.getInactiveTextColor()));
      rows.add(row);
    }
    title.setText(EiDbBundle.message("ai.files.fixed", files.rows().size()));
    title.setVisible(!files.rows().isEmpty());
    apply.setVisible(files.ready());
    keep.setVisible(files.replaces());
    undo.setVisible(files.applied());
    revalidate();
    repaint();
  }

  /** 이어서 고치는 동안에는 보기만 한다. */
  void lock(boolean locked) {
    files.lock(locked);
    refresh();
  }

  /** 새 목록이 나온 뒤에는 이미 넣은 것만 되돌릴 수 있다. */
  void retire() {
    files.retire();
    refresh();
  }

  private static JBLabel colored(String text, Color color) {
    JBLabel l = new JBLabel(text);
    l.setForeground(color);
    return l;
  }
}
