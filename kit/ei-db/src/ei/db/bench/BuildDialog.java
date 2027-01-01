package ei.db.bench;

import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.ui.EditorTextField;
import com.intellij.ui.components.JBCheckBox;
import com.intellij.ui.components.JBTextArea;
import com.intellij.util.ui.JBUI;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.JComponent;
import javax.swing.JPanel;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.util.List;

/** 새 SQL 만들기: 위에서 고르는 대로 아래 SQL 이 바뀌고, 「이 SQL 쓰기」 로 작업대에 넘긴다. 접속 · JOIN 방식 · 바인드 변수는 작업대에서 고른 것을 쓴다. */
final class BuildDialog extends DialogWrapper {
  private static final float SPLIT = 0.62f;
  private static final String DETAILS_KEY = "ei.db.bench.details";

  private final Dimension firstSize;
  private final Bench bench;
  private final EditorTextField sql;
  private final JBTextArea notes = QueryBenchDialog.sentence();
  /** 하나만 쓴다: 테이블을 고르며 만들기면 builder, 하고 싶은 일로 만들기면 purpose. */
  private final BuilderPanel builder;
  private final PatternPanel purpose;

  BuildDialog(Project project, Component parent, Bench from, boolean byTable) {
    super(project, parent, true, IdeModalityType.IDE);
    firstSize = parent.getSize();
    sql = QueryBenchDialog.sqlField(project);
    bench = new Bench(project, this::fill, m -> fill(sql.getText(), List.of("읽지 못했습니다: " + m)));
    bench.setStyle(from.style());
    bench.setBind(from.bind());
    bench.setConfig(from.config());
    builder = byTable ? new BuilderPanel(bench) : null;
    purpose = byTable ? null : new PatternPanel(bench);
    setTitle(byTable ? "테이블 골라 처음부터 만들기" : "하고 싶은 일로 만들기");
    setOKButtonText("이 SQL 쓰기");
    init();
    if (byTable) {
      builder.setDetails(BenchSettings.getBoolean(project, DETAILS_KEY, false));
      builder.connectionChanged();
      builder.changed();
    } else {
      purpose.connectionChanged();
      purpose.refresh();
    }
  }

  String sql() { return sql.getText(); }

  private void fill(String text, List<String> lines) {
    sql.setText(text);
    notes.setText(String.join("\n", lines));
    notes.setVisible(!lines.isEmpty());
    setOKActionEnabled(!text.isBlank());
  }

  @Override
  protected @NotNull JComponent createCenterPanel() {
    notes.setBorder(JBUI.Borders.empty(4, 8));
    JPanel bottom = new JPanel(new BorderLayout());
    bottom.add(sql, BorderLayout.CENTER);
    bottom.add(notes, BorderLayout.SOUTH);
    if (builder == null) {
      JPanel p = new JPanel(new BorderLayout());
      p.add(purpose.component(), BorderLayout.NORTH);
      p.add(QueryBenchDialog.column(QueryBenchDialog.label("SQL"), null, bottom), BorderLayout.CENTER);
      return p;
    }
    JBCheckBox details = new JBCheckBox("자세히 (별칭 · HAVING · 건너뛸 건수 · DISTINCT)", BenchSettings.getBoolean(bench.project, DETAILS_KEY, false));
    details.addActionListener(e -> {
      BenchSettings.set(bench.project, DETAILS_KEY, details.isSelected());
      builder.setDetails(details.isSelected());
      builder.changed();
    });
    return QueryBenchDialog.splitter(true, SPLIT, "buildSplit", builder.component(), QueryBenchDialog.column(QueryBenchDialog.label("SQL"), details, bottom));
  }

  @Override
  public Dimension getInitialSize() { return firstSize; }

  @Override
  protected @Nullable String getDimensionServiceKey() { return "ei.db.QueryBuild." + (builder == null ? "purpose" : "table"); }

  @Override
  protected void dispose() {
    if (builder != null) builder.close();
    bench.close();
    super.dispose();
  }
}
