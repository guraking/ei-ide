package ei.db.bench;

import com.intellij.ui.ScrollPaneFactory;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.JBList;
import com.intellij.util.ui.FormBuilder;
import com.intellij.util.ui.JBUI;
import com.intellij.util.ui.UIUtil;
import ei.db.DbConfig;
import ei.db.console.ConsoleRun;

import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JPanel;
import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/** 「SQL 다루기」 에서 아래 영역에 펴는 도구: SELECT → UPDATE · DELETE(바뀔 건수 먼저), WITH 단계마다 실행. 바꾼 문장은 SQL 영역에 다시 놓는다. */
final class ToolsPanel {
  private final Bench bench;
  private final Supplier<String> sql;
  private final JBLabel dmlCount = new JBLabel();
  private final JBList<SqlTools.Cte> cteList = new JBList<>();
  private final JBLabel cteStatus = new JBLabel();
  /** UPDATE · DELETE 로 바꾸기 전의 SELECT(건수는 이것으로 센다). */
  private String dmlSource;
  /** 바꿔 놓은 UPDATE · DELETE. SQL 칸의 조건이 이것과 달라졌으면 dmlSource 로 센 건수가 맞지 않는다. */
  private String dmlSql;

  ToolsPanel(Bench bench, Supplier<String> sql) {
    this.bench = bench;
    this.sql = sql;
  }

  JComponent dmlTab() {
    JButton update = new JButton("UPDATE 로");
    update.addActionListener(e -> toDml(true));
    JButton delete = new JButton("DELETE 로");
    delete.addActionListener(e -> toDml(false));
    JButton count = blue(new JButton("바뀔 건수 카운트"));
    count.addActionListener(e -> {
      if (dmlSource == null) {
        dmlCount.setText("먼저 UPDATE · DELETE 로 바꾸세요.");
        return;
      }
      if (!SqlTools.sameCondition(dmlSql, sql.get())) {
        dmlCount.setText("SQL 영역의 조건이 바뀌었습니다. 다시 UPDATE · DELETE 로 바꾼 뒤 카운트하세요.");
        return;
      }
      dmlCount.setText("카운트 중…");
      bench.count(dmlSource, t -> dmlCount.setText("바뀔 행: " + t));
    });
    dmlCount.setForeground(UIUtil.getContextHelpForeground());
    return page("확인한 SELECT 를 같은 조건의 UPDATE · DELETE 로 바꿉니다. 실행 전에 「바뀔 건수 카운트」 로 몇 건이 바뀌는지 먼저 보세요. 다른 테이블 조건은 EXISTS 로 옮깁니다.",
        buttons(update, delete, count), dmlCount);
  }

  private void toDml(boolean update) {
    String select = sql.get();
    try {
      SqlTools.Dml d = update ? SqlTools.toUpdate(select, bench.kind(), bench.bind()) : SqlTools.toDelete(select, bench.kind());
      dmlSource = select;
      dmlSql = d.sql();
      dmlCount.setText("「바뀔 건수 카운트」 로 먼저 확인하세요.");
      List<String> notes = new ArrayList<>();
      notes.add("대상 테이블: " + d.table());
      if (!d.note().isEmpty()) notes.add(d.note());
      bench.replace(d.sql(), notes);
    } catch (IllegalArgumentException ex) {
      bench.show(select, List.of(ex.getMessage()));
    }
  }

  JComponent cteTab() {
    JButton read = new JButton("단계 다시 읽기");
    read.addActionListener(e -> {
      List<SqlTools.Cte> list = SqlTools.ctes(sql.get());
      cteList.setListData(list.toArray(new SqlTools.Cte[0]));
      cteStatus.setText(list.isEmpty() ? "WITH 로 시작하는 문장이 아닙니다." : "단계를 고르고 「이 단계까지 실행」 을 누르세요.");
    });
    JButton run = blue(new JButton("이 단계까지 실행"));
    run.addActionListener(e -> {
      int i = cteList.getSelectedIndex();
      DbConfig c = bench.config();
      if (i < 0 || c == null) {
        cteStatus.setText(c == null ? "접속을 먼저 고르세요." : "단계를 고르세요.");
        return;
      }
      try {
        ConsoleRun.runSql(bench.project, c, SqlTools.upTo(sql.get(), i));
      } catch (IllegalArgumentException ex) {
        cteStatus.setText("SQL 이 바뀌었습니다. 단계를 다시 읽으세요.");
      }
    });
    JButton show = new JButton("문장만 보기");
    show.addActionListener(e -> {
      int i = cteList.getSelectedIndex();
      if (i < 0) return;
      try {
        bench.replace(SqlTools.upTo(sql.get(), i), List.of("이 단계 결과만 보는 문장입니다."));
      } catch (IllegalArgumentException ex) {
        cteStatus.setText("SQL 이 바뀌었습니다. 단계를 다시 읽으세요.");
      }
    });
    cteList.setCellRenderer(com.intellij.ui.SimpleListCellRenderer.create("", SqlTools.Cte::name));
    cteList.getEmptyText().setText("WITH 단계가 없습니다");
    read.doClick();
    JPanel p = new JPanel(new BorderLayout(0, JBUI.scale(6)));
    p.setBorder(JBUI.Borders.empty(8));
    JPanel top = new JPanel(new BorderLayout());
    top.add(note("WITH 로 나눈 긴 쿼리를 단계마다 실행해 중간 결과를 봅니다. 어느 단계에서 건수가 틀어지는지 찾을 때 씁니다."), BorderLayout.NORTH);
    top.add(buttons(read, run, show), BorderLayout.SOUTH);
    p.add(top, BorderLayout.NORTH);
    p.add(ScrollPaneFactory.createScrollPane(cteList, true), BorderLayout.CENTER);
    p.add(cteStatus, BorderLayout.SOUTH);
    return p;
  }

  private static JComponent page(String text, JComponent... rows) {
    FormBuilder f = FormBuilder.createFormBuilder().addComponent(note(text));
    for (JComponent r : rows) f.addComponent(r);
    JPanel p = f.addComponentFillVertically(new JPanel(), 0).getPanel();
    p.setBorder(JBUI.Borders.empty(8));
    return p;
  }

  /** 좁으면 줄을 바꿔 다 보이는 설명. */
  private static JComponent note(String text) {
    JComponent label = QueryBenchDialog.sentence(text);
    label.setBorder(JBUI.Borders.emptyBottom(4));
    return label;
  }

  static JPanel buttons(JComponent... items) {
    JPanel p = new JPanel(new FlowLayout(FlowLayout.LEFT, JBUI.scale(4), 0));
    for (JComponent c : items) p.add(c);
    return p;
  }

  /** 주요 단추: 파란 바탕 흰 글. */
  static JButton blue(JButton b) {
    b.putClientProperty(com.intellij.ide.ui.laf.darcula.ui.DarculaButtonUI.DEFAULT_STYLE_KEY, true);
    return b;
  }
}
