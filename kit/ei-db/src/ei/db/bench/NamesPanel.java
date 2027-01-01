package ei.db.bench;

import com.intellij.icons.AllIcons;
import com.intellij.ui.DocumentAdapter;
import com.intellij.ui.ScrollPaneFactory;
import com.intellij.ui.components.JBLabel;
import com.intellij.util.ui.FormBuilder;
import com.intellij.util.ui.JBUI;
import com.intellij.util.ui.UIUtil;
import ei.db.Meta;
import ei.db.gen.Names;
import org.jetbrains.annotations.NotNull;

import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.Scrollable;
import javax.swing.event.DocumentEvent;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.Rectangle;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 「내 이름으로 바꾸기」: SQL 에 쓰인 테이블 · 칼럼마다 줄 하나, 거기서 내 테이블 · 칼럼을 고르면 apply 가 바꾼 SQL 을 준다.
 * 접속한 DB 에 같은 이름이 있으면 그 이름을 미리 채운다. 비운 줄은 SQL 에 쓰인 이름 그대로다.
 * 고른 이름은 창이 열려 있는 동안 다른 예제에도 그대로 쓴다.
 */
final class NamesPanel {
  private static final int PADDING = 8;
  private static final int COLUMN_INDENT = 20;
  private static final int SCROLL_STEP = 24;
  private static final String NO_TABLES = "테이블 목록을 아직 읽지 못했습니다. 위에서 접속을 확인하세요. 이름을 직접 입력해도 됩니다.";
  private static final String NO_COLUMNS = "위에서 내 테이블을 먼저 고르세요. 이름을 직접 입력해도 됩니다.";

  private final Bench bench;
  private final Runnable changed;
  private final JPanel form = new WidthPanel();
  private final JBLabel left = new JBLabel();
  private String base = "";
  private List<ExampleNames.Table> found = List.of();
  /** 「테이블」 · 「테이블.칼럼」(SQL 에 쓰인 이름, 대문자) → 내 이름. */
  private final Map<String, String> mine = new HashMap<>();
  private final Map<String, PickField> fields = new LinkedHashMap<>();
  private List<Meta.Table> tables = List.of();
  /** 내 테이블 이름(대문자) → 그 칼럼. */
  private final Map<String, List<Meta.Column>> columns = new HashMap<>();
  private boolean filling;

  /** changed: 고른 이름이 바뀔 때마다 부른다. */
  NamesPanel(Bench bench, Runnable changed) {
    this.bench = bench;
    this.changed = changed;
    left.setForeground(UIUtil.getContextHelpForeground());
  }

  JComponent component() { return ScrollPaneFactory.createScrollPane(form, true); }

  /** 아직 안 고른 줄 수를 보이는 글. */
  JBLabel leftLabel() { return left; }

  /** 접속이 바뀌면 고른 이름과 읽어 둔 목록을 버리고 새 접속의 테이블을 읽는다. */
  void connectionChanged() {
    mine.clear();
    columns.clear();
    tables = List.of();
    bench.tables(all -> {
      tables = all;
      fillKnown();
    });
  }

  /** sql 에 쓰인 이름으로 줄을 다시 만든다. */
  void show(String sql) {
    base = sql;
    List<ExampleNames.Table> now = ExampleNames.find(sql);
    if (!now.equals(found) || fields.isEmpty()) {
      found = now;
      build();
    }
    fillKnown();
  }

  /** 사람이 고친 SQL 로 바꾼다. 그 안에 이미 든 내 이름은 고른 것으로 둔다. */
  void edited(String sql) {
    Set<String> used = new HashSet<>();
    for (String v : mine.values()) used.add(key(v));
    for (ExampleNames.Table t : ExampleNames.find(sql)) {
      if (used.contains(t.name())) mine.put(t.name(), t.name());
      for (String c : t.columns()) if (used.contains(c)) mine.put(t.name() + "." + c, c);
    }
    found = List.of();
    show(sql);
  }

  /** 고른 이름을 모두 비운다. */
  void clear() {
    mine.clear();
    found = List.of();
    show(base);
  }

  /** 고른 이름으로 바꾼 SQL. */
  String apply() {
    Map<String, String> names = new HashMap<>();
    for (Map.Entry<String, String> e : mine.entrySet()) {
      String from = e.getKey().substring(e.getKey().indexOf('.') + 1);
      // 같은 이름이면 SQL 에 쓰인 대소문자 · 따옴표를 그대로 둔다.
      if (!e.getValue().isBlank() && !key(e.getValue()).equals(from)) names.put(e.getKey(), e.getValue());
    }
    return ExampleNames.apply(base, found, names);
  }

  private void build() {
    fields.clear();
    FormBuilder f = FormBuilder.createFormBuilder();
    for (ExampleNames.Table t : found) {
      JBLabel table = new JBLabel(t.name(), AllIcons.Nodes.DataTables, JBLabel.LEADING);
      f.addLabeledComponent(table, pick(t, t.name(), "내 테이블 고르기", NO_TABLES));
      for (String c : t.columns()) {
        JBLabel column = new JBLabel(c);
        column.setBorder(JBUI.Borders.emptyLeft(COLUMN_INDENT));
        f.addLabeledComponent(column, pick(t, t.name() + "." + c, "칼럼 고르기", NO_COLUMNS));
      }
    }
    if (found.isEmpty()) {
      JBLabel none = new JBLabel("이 SQL 에는 바꿀 테이블 이름이 없습니다.");
      none.setForeground(UIUtil.getContextHelpForeground());
      none.setAllowAutoWrapping(true);
      f.addComponent(none);
    }
    JPanel p = f.getPanel();
    p.setBorder(JBUI.Borders.empty(PADDING));
    form.removeAll();
    form.add(p, BorderLayout.NORTH);
    form.revalidate();
    form.repaint();
  }

  private JComponent pick(ExampleNames.Table t, String key, String hint, String emptyText) {
    boolean isTable = key.equals(t.name());
    PickField f = new PickField(() -> false, () -> isTable ? tableItems() : columnItems(t), emptyText);
    f.field.setText(mine.getOrDefault(key, ""));
    f.field.getEmptyText().setText(hint);
    f.field.getDocument().addDocumentListener(new DocumentAdapter() {
      @Override
      protected void textChanged(@NotNull DocumentEvent e) {
        if (filling) return;
        mine.put(key, f.field.getText().strip());
        if (isTable) loadColumns(t);
        named();
        changed.run();
      }
    });
    fields.put(key, f);
    return PatternPanel.full(f.field);
  }

  private List<String> tableItems() {
    List<String> out = new ArrayList<>();
    for (Meta.Table t : tables) out.add(Names.sql(bench.kind(), t.name()) + gap(t.comment()));
    return out;
  }

  private List<String> columnItems(ExampleNames.Table t) {
    List<String> out = new ArrayList<>();
    for (Meta.Column c : columns.getOrDefault(key(mine.getOrDefault(t.name(), "")), List.of())) {
      out.add(Names.sql(bench.kind(), c.name()) + PickText.COMMENT_GAP + c.typeLabel() + (c.comment() == null || c.comment().isBlank() ? "" : " · " + c.comment()));
    }
    return out;
  }

  private static String gap(String comment) { return comment == null || comment.isBlank() ? "" : PickText.COMMENT_GAP + comment; }

  /** 빈 테이블 줄에 접속한 DB 에 있는 같은 이름을 채우고, 고른 테이블마다 칼럼을 읽는다. */
  private void fillKnown() {
    for (ExampleNames.Table t : found) {
      if (mine.getOrDefault(t.name(), "").isBlank() && table(t.name()) != null) fill(t.name(), Names.sql(bench.kind(), table(t.name()).name()));
      loadColumns(t);
    }
    named();
  }

  private void loadColumns(ExampleNames.Table t) {
    String name = mine.getOrDefault(t.name(), "");
    Meta.Table real = table(name);
    if (real == null) return;
    bench.columns(real.name(), list -> {
      if (!name.equals(mine.get(t.name())) || !found.contains(t) || list.isEmpty()) return;
      columns.put(key(name), list);
      for (String c : t.columns()) fillColumn(t, c, list);
      named();
      changed.run();
    });
  }

  /** 그 테이블에 없는 칼럼 이름은 비우고, 빈 줄은 같은 이름의 칼럼이 있으면 채운다. */
  private void fillColumn(ExampleNames.Table t, String column, List<Meta.Column> list) {
    String key = t.name() + "." + column;
    String now = mine.getOrDefault(key, "");
    String same = "";
    for (Meta.Column c : list) {
      if (!now.isBlank() && c.name().equalsIgnoreCase(key(now))) return;
      if (c.name().equalsIgnoreCase(column)) same = Names.sql(bench.kind(), c.name());
    }
    fill(key, same);
  }

  private void fill(String key, String value) {
    mine.put(key, value);
    PickField f = fields.get(key);
    if (f == null || f.field.getText().equals(value)) return;
    filling = true;
    try {
      f.field.setText(value);
    } finally {
      filling = false;
    }
  }

  private void named() {
    int blank = blanks().size();
    left.setText(blank == 0 ? "" : "안 고른 이름 " + blank + "개");
  }

  /** DB 에러가 아직 안 고른 이름 때문인지. ORA-00942 는 글에 테이블 이름이 없다. */
  boolean blankIn(String error) {
    String text = error.toUpperCase(Locale.ROOT);
    for (String key : blanks()) {
      if (text.contains(key.substring(key.indexOf('.') + 1)) || text.contains("ORA-00942") && key.indexOf('.') < 0) return true;
    }
    return false;
  }

  /** 아직 안 고른 이름의 키. */
  private List<String> blanks() {
    List<String> blank = new ArrayList<>();
    for (String key : fields.keySet()) if (mine.getOrDefault(key, "").isBlank()) blank.add(key);
    return blank;
  }

  private Meta.Table table(String name) {
    for (Meta.Table t : tables) if (!name.isBlank() && t.name().equalsIgnoreCase(key(name))) return t;
    return null;
  }

  /** 따옴표를 벗긴 단순 이름(대문자). */
  private static String key(String name) { return SqlParts.simpleName(name).replace("\"", "").toUpperCase(Locale.ROOT); }

  /** 줄이 영역 폭을 따라 줄어 옆으로 넘기지 않는다. */
  private static final class WidthPanel extends JPanel implements Scrollable {
    WidthPanel() { super(new BorderLayout()); }

    @Override
    public Dimension getPreferredScrollableViewportSize() { return getPreferredSize(); }

    @Override
    public int getScrollableUnitIncrement(Rectangle visible, int orientation, int direction) { return JBUI.scale(SCROLL_STEP); }

    @Override
    public int getScrollableBlockIncrement(Rectangle visible, int orientation, int direction) { return visible.height; }

    @Override
    public boolean getScrollableTracksViewportWidth() { return true; }

    @Override
    public boolean getScrollableTracksViewportHeight() { return false; }
  }
}
