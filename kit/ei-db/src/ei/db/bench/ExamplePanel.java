package ei.db.bench;

import com.intellij.ui.ColoredListCellRenderer;
import com.intellij.ui.DocumentAdapter;
import com.intellij.ui.JBSplitter;
import com.intellij.ui.ScrollPaneFactory;
import com.intellij.ui.SearchTextField;
import com.intellij.ui.SimpleTextAttributes;
import com.intellij.ui.components.JBList;
import com.intellij.ui.components.JBTextArea;
import com.intellij.util.ui.JBFont;
import com.intellij.util.ui.JBUI;
import ei.db.DbKind;
import ei.db.Meta;
import ei.db.ai.AiPrompt;
import ei.db.ai.ide.AiAvailability;
import ei.db.ai.ide.AiIde;
import org.jetbrains.annotations.NotNull;

import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.event.DocumentEvent;
import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

/**
 * 「예제 모음」 탭: 왼쪽 위 찾기 칸 · 목록, 오른쪽 위 설명 · 아래 SQL 칸(작업대가 slot 에 붙인다).
 * 위에서 옛 방식을 고르면 JOIN 을 쉼표 · WHERE 로 바꿔 보인다(JoinStyleConvert.toOldOrSame).
 * 찾기는 묶음 · 제목 · 설명 · 두 DB 의 SQL 글에서 띄어 쓴 낱말을 모두 담은 예제만 남긴다(대소문자 무시).
 * 「AI 로 내 테이블에 맞추기」: 내 테이블을 고르면 그 칼럼과 예제를 이 PC 의 AI 에게 보내 이름 짝만 받고, 바꿔 끼우기는 AiPrompt.apply 가 한다.
 */
final class ExamplePanel {
  private static final float SPLIT = 0.35f;

  private final Bench bench;
  private final SearchTextField search = new SearchTextField(false);
  private final JBList<Examples.Example> list = new JBList<>(Examples.ALL);
  private final JBTextArea description = new JBTextArea();
  private final JButton aiMap = new JButton("AI 로 내 테이블에 맞추기");
  private final JBSplitter root = new JBSplitter(false, SPLIT);
  /** Examples.ALL 과 같은 순서의 찾기용 소문자 글(묶음 · 제목 · 설명 · 두 DB 의 SQL). 글자를 칠 때마다 다시 만들지 않게 한 번만 만든다. */
  private final List<String> haystacks = new ArrayList<>(Examples.ALL.size());
  /** 첫 예제를 저절로 고르는 것은 한 번뿐이다(찾기로 선택이 풀린 뒤에는 다시 고르지 않는다). */
  private boolean firstPicked;

  ExamplePanel(Bench bench, JComponent slot) {
    this.bench = bench;
    for (Examples.Example e : Examples.ALL) {
      haystacks.add((e.group() + " " + e.title() + " " + e.description() + " " + e.oracle() + " " + e.postgres()).toLowerCase(Locale.ROOT));
    }
    list.setCellRenderer(new ColoredListCellRenderer<>() {
      @Override
      protected void customizeCellRenderer(@NotNull JList<? extends Examples.Example> l, Examples.Example e, int index, boolean selected, boolean focus) {
        append(e.group() + "  ", SimpleTextAttributes.GRAYED_ATTRIBUTES);
        append(e.title());
      }
    });
    list.getEmptyText().setText("맞는 예제가 없습니다");
    list.addListSelectionListener(e -> { if (!e.getValueIsAdjusting()) refresh(); });
    search.getTextEditor().getEmptyText().setText("찾기 (예: 중복, 누적, MERGE, 날짜)");
    search.addDocumentListener(new DocumentAdapter() {
      @Override
      protected void textChanged(@NotNull DocumentEvent e) { filter(); }
    });
    description.setEditable(false);
    description.setFont(JBFont.label());
    description.setLineWrap(true);
    description.setWrapStyleWord(true);
    description.setOpaque(false);
    description.setBorder(JBUI.Borders.empty(4, 8, 8, 8));
    JPanel left = new JPanel(new BorderLayout(0, JBUI.scale(4)));
    left.add(search, BorderLayout.NORTH);
    left.add(ScrollPaneFactory.createScrollPane(list), BorderLayout.CENTER);
    aiMap.setToolTipText("내 테이블을 고르면 AI 가 예제의 테이블 · 칼럼 이름을 내 것으로 바꿉니다(이 PC 의 AI 도우미, 밖으로 안 나감).");
    aiMap.setEnabled(false);
    aiMap.addActionListener(e -> mapToMine());
    JPanel head = new JPanel(new BorderLayout());
    head.add(description, BorderLayout.CENTER);
    JPanel buttonRow = new JPanel(new FlowLayout(FlowLayout.LEFT, JBUI.scale(8), 0));
    buttonRow.setBorder(JBUI.Borders.empty(0, 4, 4, 4));
    buttonRow.add(aiMap);
    buttonRow.setVisible(AiAvailability.usable());
    head.add(buttonRow, BorderLayout.SOUTH);
    JPanel right = new JPanel(new BorderLayout());
    right.add(head, BorderLayout.NORTH);
    right.add(slot, BorderLayout.CENTER);
    root.setSplitterProportionKey("ei.db.bench.examples.split");
    root.setHonorComponentsMinimumSize(false);
    root.setFirstComponent(left);
    root.setSecondComponent(right);
  }

  JComponent component() { return root; }

  private void filter() {
    String[] words = search.getText().strip().toLowerCase(Locale.ROOT).split("\\s+");
    Examples.Example keep = list.getSelectedValue();
    List<Examples.Example> shown = new ArrayList<>();
    for (int i = 0; i < Examples.ALL.size(); i++) {
      Examples.Example e = Examples.ALL.get(i);
      String hay = haystacks.get(i);
      boolean all = true;
      for (String w : words) if (!w.isEmpty() && !hay.contains(w)) all = false;
      if (all) shown.add(e);
    }
    list.setListData(shown.toArray(new Examples.Example[0]));
    if (keep != null && shown.contains(keep)) list.setSelectedValue(keep, true);
  }

  void refresh() {
    // 탭을 처음 열면 첫 예제를 골라 SQL 이 채워진 채로 시작한다(고르면 선택 알림이 refresh 를 다시 부른다).
    if (!firstPicked && list.getSelectedValue() == null && list.getModel().getSize() > 0) {
      firstPicked = true;
      list.setSelectedIndex(0);
      return;
    }
    Examples.Example e = list.getSelectedValue();
    aiMap.setEnabled(e != null);
    if (e == null) {
      description.setText("왼쪽에서 예제를 고르세요(위 검색 필드에 단어를 입력하면 필터링합니다). 예제 " + Examples.ALL.size() + "개. 테이블 이름(ORDERS · CUSTOMER 등)은 예시입니다.");
      bench.show("", List.of());
      return;
    }
    description.setText(e.title() + "\n" + e.description());
    List<String> notes = new ArrayList<>(List.of("예시 테이블 이름을 실제 테이블로 바꿔 쓰세요. 「AI 로 내 테이블에 맞추기」로 바꿀 수도 있습니다."));
    bench.show(shownSql(e, notes), notes);
  }

  /** 지금 DB · 연결 모양으로 보이는 예제 SQL. 옛 방식으로 바꾸며 남긴 알림은 notes 에 더한다. */
  private String shownSql(Examples.Example e, List<String> notes) {
    String sql = e.sql(bench.kind());
    if (bench.style() == QueryBuilder.JoinStyle.OLD) {
      JoinStyleConvert.Result old = JoinStyleConvert.toOldOrSame(sql, bench.kind() == DbKind.ORACLE);
      sql = old.sql();
      notes.addAll(old.notes());
    }
    return sql;
  }

  /** 내 테이블을 고르고 → 칼럼을 읽고 → AI 가 고른 이름 짝으로 SQL 칸을 바꾼다. 바꾸기 전 문장은 「되돌리기」 로 돌아간다. */
  private void mapToMine() {
    Examples.Example e = list.getSelectedValue();
    if (e == null) return;
    String exSql = shownSql(e, new ArrayList<>());
    if (bench.config() == null) {
      bench.show(exSql, List.of("「AI 로 내 테이블에 맞추기」는 위에서 접속을 고른 뒤 쓸 수 있습니다."));
      return;
    }
    DbKind kind = bench.kind();
    bench.tables(all -> {
      TablePickDialog pick = new TablePickDialog(bench.project, all);
      if (!pick.showAndGet() || pick.picked().isEmpty()) return;
      describe(pick.picked(), 0, new ArrayList<>(), described -> {
        Set<String> known = new HashSet<>();
        for (AiPrompt.Table t : described) {
          known.add(t.name());
          for (AiPrompt.Column c : t.columns()) known.add(c.name());
        }
        String question = AiPrompt.mapQuestion(e.title(), exSql, AiPrompt.names(exSql), AiPrompt.schema(described));
        AiIde.ask(bench.project, "AI 가 예제를 내 테이블로 맞추는 중", AiPrompt.system(kind), question, answer -> {
          if (bench.closed()) return;
          AiPrompt.Mapped m = AiPrompt.apply(exSql, AiPrompt.parseMap(answer), known);
          List<String> notes = new ArrayList<>();
          notes.add(m.applied().isEmpty() ? "AI 가 맞는 이름을 고르지 못해 바꾼 것이 없습니다." : "바꾼 이름: " + pairs(m.applied()));
          if (!m.skipped().isEmpty()) notes.add("내 테이블에 없어 안 바꾼 것: " + pairs(m.skipped()));
          notes.add("바꾼 뒤 「실행해 보기」 로 확인하세요. 남은 예시 이름은 직접 수정합니다.");
          bench.replace(m.sql(), notes);
        });
      });
    });
  }

  /** 고른 테이블의 칼럼을 차례로 읽어 AI 설명으로(읽기는 Bench 가 풀 스레드에서, 이어 하기는 화면 스레드에서). */
  private void describe(List<Meta.Table> tables, int at, List<AiPrompt.Table> out, Consumer<List<AiPrompt.Table>> done) {
    if (at >= tables.size()) {
      done.accept(out);
      return;
    }
    Meta.Table t = tables.get(at);
    bench.columns(t.name(), cols -> {
      List<AiPrompt.Column> cs = new ArrayList<>();
      for (Meta.Column c : cols) cs.add(new AiPrompt.Column(c.name(), c.type(), c.pk(), c.comment()));
      out.add(new AiPrompt.Table(t.name(), t.comment(), cs));
      describe(tables, at + 1, out, done);
    });
  }

  private static String pairs(Map<String, String> m) {
    List<String> out = new ArrayList<>();
    for (Map.Entry<String, String> e : m.entrySet()) out.add(e.getKey() + " → " + e.getValue());
    return String.join(", ", out);
  }
}
