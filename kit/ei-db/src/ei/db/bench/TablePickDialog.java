package ei.db.bench;

import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.ui.CheckBoxList;
import com.intellij.ui.DocumentAdapter;
import com.intellij.ui.ScrollPaneFactory;
import com.intellij.ui.SearchTextField;
import com.intellij.util.ui.JBUI;
import ei.db.Meta;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.event.DocumentEvent;
import java.awt.BorderLayout;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 테이블 여러 개 고르기: 위 찾기 칸(이름 · 주석에 그 글이 든 것만), 아래 체크 목록. 거른 뒤에도 고른 것은 그대로 남는다.
 */
final class TablePickDialog extends DialogWrapper {
  /** 고를 수 있는 테이블 수 한도(AI 에게 보내는 칼럼 설명이 엔진 글 칸에 들게). */
  static final int MAX_PICK = 8;

  private final List<Meta.Table> all;
  private final Map<String, Meta.Table> picked = new LinkedHashMap<>();
  private final SearchTextField search = new SearchTextField(false);
  private final CheckBoxList<Meta.Table> list = new CheckBoxList<>();

  TablePickDialog(Project project, List<Meta.Table> all) {
    super(project, true);
    this.all = all;
    setTitle("내 테이블 고르기 (최대 " + MAX_PICK + "개)");
    setOKButtonText("AI 로 맞추기");
    init();
    fill();
  }

  List<Meta.Table> picked() { return new ArrayList<>(picked.values()); }

  @Override
  protected @Nullable JComponent createCenterPanel() {
    search.getTextEditor().getEmptyText().setText("찾기 (테이블 이름 · 주석)");
    search.addDocumentListener(new DocumentAdapter() {
      @Override
      protected void textChanged(@NotNull DocumentEvent e) { fill(); }
    });
    list.setCheckBoxListListener((index, value) -> {
      Meta.Table t = list.getItemAt(index);
      if (t == null) return;
      if (!value) picked.remove(t.name());
      else if (picked.size() < MAX_PICK) picked.put(t.name(), t);
      else list.setItemSelected(t, false);
      setOKActionEnabled(!picked.isEmpty());
    });
    setOKActionEnabled(false);
    JPanel p = new JPanel(new BorderLayout(0, JBUI.scale(4)));
    p.add(search, BorderLayout.NORTH);
    p.add(ScrollPaneFactory.createScrollPane(list), BorderLayout.CENTER);
    return p;
  }

  @Override
  public @Nullable JComponent getPreferredFocusedComponent() { return search.getTextEditor(); }

  @Override
  protected @Nullable String getDimensionServiceKey() { return "ei.db.bench.TablePick"; }

  private void fill() {
    String q = search.getText().strip().toLowerCase(Locale.ROOT);
    list.clear();
    for (Meta.Table t : all) {
      String hay = (t.name() + " " + (t.comment() == null ? "" : t.comment())).toLowerCase(Locale.ROOT);
      if (!q.isEmpty() && !hay.contains(q)) continue;
      String label = t.comment() == null || t.comment().isBlank() ? t.name() : t.name() + "  " + t.comment().strip();
      list.addItem(t, label, picked.containsKey(t.name()));
    }
  }
}
