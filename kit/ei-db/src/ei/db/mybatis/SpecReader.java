package ei.db.mybatis;

import com.intellij.icons.AllIcons;
import com.intellij.ide.util.PropertiesComponent;
import com.intellij.openapi.Disposable;
import com.intellij.openapi.fileChooser.FileChooser;
import com.intellij.openapi.fileChooser.FileChooserDescriptor;
import com.intellij.openapi.fileChooser.FileChooserDescriptorFactory;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.ComboBox;
import com.intellij.openapi.util.Disposer;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.ui.CollectionComboBoxModel;
import com.intellij.ui.SimpleListCellRenderer;
import ei.db.DbConfig;
import ei.db.DbSettings;
import ei.db.EiDbBundle;
import ei.db.Notify;
import ei.db.ai.AiImages;
import ei.db.ai.ide.AiAvailability;
import ei.db.ai.ide.AiIde;
import ei.db.front.FixRank;
import org.jetbrains.annotations.Nullable;

import javax.swing.JButton;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** 「고칠 곳 찾기」 · 「새로 만들기」 가 같이 쓰는 것: 요청 칸에 붙인 캡처를 글로 바꾸기, 테이블 · 칼럼을 읽을 접속 고르기. */
final class SpecReader {
  final JButton button = new JButton(EiDbBundle.message("codeflow.new.spec"), AllIcons.FileTypes.Image);
  /** 매퍼 실행 창 · 매퍼 검사와 같은 접속을 쓴다. */
  final ComboBox<DbConfig> connection = new ComboBox<>();

  private final Project project;
  private final RequestBox request;
  private final FixRank.Prompt prompt;
  private final Consumer<String> status;
  private final Supplier<@Nullable List<String>> mappers;
  /** 다른 일(찾기 · 고치기)과 따로 돈다. */
  private final CodeFlowView.Runner reader;
  /** 아직 글로 바꾸지 못한 캡처들. 맨 앞은 읽는 중이다. */
  private final List<String> images = new ArrayList<>();
  /** 마지막에 알린 테이블 이야기. */
  private String told = "";
  private boolean filling;

  /** status 는 진행을 보일 곳, mappers 는 이름을 견줄 때 같이 볼 매퍼 SQL 들(null 이면 견주지 않는다). */
  SpecReader(Project project, Disposable parent, RequestBox request, FixRank.Prompt prompt, Supplier<@Nullable List<String>> mappers, Consumer<String> status) {
    this.project = project;
    this.request = request;
    this.prompt = prompt;
    this.status = status;
    this.mappers = mappers;
    reader = new CodeFlowView.Runner(project);
    Disposer.register(parent, reader);
    request.onImage(this::read, m -> Notify.warning(project, m));
    button.setToolTipText(EiDbBundle.message("codeflow.new.spec.tip"));
    button.addActionListener(e -> pick());
    connection.setRenderer(SimpleListCellRenderer.create("", MyBatisRunDialog::connectionLabel));
    connection.setToolTipText(EiDbBundle.message("codeflow.new.db.tip"));
    connection.addActionListener(e -> {
      if (!filling && db() != null) PropertiesComponent.getInstance(project).setValue(MyBatisRunDialog.CONNECTION_KEY, db().id);
    });
  }

  /** AI 를 쓸 수 있는지와 접속 목록을 다시 본다. */
  void refresh() {
    button.setVisible(AiAvailability.usable());
    List<DbConfig> all = DbSettings.getInstance().connections();
    connection.setVisible(AiAvailability.usable() && !all.isEmpty());
    filling = true;
    try {
      connection.setModel(new CollectionComboBoxModel<>(new ArrayList<>(all), MapperSqlInspection.connection(project)));
    }
    finally {
      filling = false;
    }
  }

  @Nullable DbConfig db() { return connection.getSelectedItem() instanceof DbConfig c ? c : null; }

  /** 캡처를 아직 읽는 중이면 알리고 true. */
  boolean reading() {
    if (images.isEmpty()) return false;
    Notify.warning(project, EiDbBundle.message("codeflow.new.spec.wait"));
    return true;
  }

  /** DB 를 못 읽었거나 요청에 DB 에 없는 이름이 있으면 알린다. 같은 말은 한 번만. */
  void tell(NewTables t) {
    String now = t.error() != null ? EiDbBundle.message("codeflow.new.db.failed", t.error())
                 : t.unknown().isEmpty() ? "" : EiDbBundle.message(t.names().isEmpty() ? "codeflow.new.db.no.table" : "codeflow.new.db.unknown", String.join(", ", t.unknown()));
    if (!now.isEmpty() && !now.equals(told)) Notify.warning(project, now);
    told = now;
  }

  private void pick() {
    FileChooserDescriptor filter = FileChooserDescriptorFactory.createMultipleFilesNoJarsDescriptor().withExtensionFilter(EiDbBundle.message("codeflow.new.spec"), "png", "jpg", "jpeg", "gif", "bmp");
    for (VirtualFile f : FileChooser.chooseFiles(filter, project, null)) {
      try {
        read(AiImages.fromFile(f.toNioPath()));
      }
      catch (IOException | UnsupportedOperationException e) {
        Notify.warning(project, String.valueOf(e.getMessage()));
      }
    }
  }

  /** 캡처 한 장을 글로 바꿔 요청 뒤에 붙인다. 읽는 중이면 차례를 기다린다. */
  private void read(String image) {
    if (!AiAvailability.usable()) {
      Notify.warning(project, EiDbBundle.message("codeflow.new.spec.no.ai"));
      return;
    }
    // AI 가 파일을 고치는 동안에는 막아 둔다.
    if (!button.isEnabled()) {
      Notify.warning(project, EiDbBundle.message("codeflow.new.spec.busy"));
      return;
    }
    images.add(image);
    if (images.size() == 1) next();
    else status.accept(EiDbBundle.message("codeflow.new.spec.reading", images.size()));
  }

  private void next() {
    String image = images.get(0);
    status.accept(EiDbBundle.message("codeflow.new.spec.reading", images.size()));
    reader.start(EiDbBundle.message("codeflow.new.spec.title"), "캡처 읽기", indicator -> AiIde.answer(project, indicator, prompt.system(), prompt.user(), List.of(image)), text -> {
      if (text == null || text.isEmpty()) {
        stopped();
        return;
      }
      request.add(text);
      images.remove(0);
      status.accept(EiDbBundle.message("codeflow.new.spec.done"));
      if (images.isEmpty()) checkNames();
      else next();
    }, this::stopped);
  }

  /** 캡처를 모두 옮긴 뒤 적힌 이름이 DB 에 있는지 본다(테이블과 칼럼이 다른 장에 있을 수 있다). */
  private void checkNames() {
    DbConfig db = db();
    String text = request.text();
    List<String> sql = mappers.get();
    if (db != null && sql != null) reader.start(EiDbBundle.message("codeflow.new.db.reading"), "테이블 읽기", indicator -> NewTables.read(project, indicator, db, text, sql), this::tell, () -> {});
  }

  private void stopped() {
    images.clear();
    status.accept(EiDbBundle.message("codeflow.new.spec.stopped"));
  }
}
