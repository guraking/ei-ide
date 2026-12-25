package ei.db.mybatis;

import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.fileTypes.FileType;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.text.StringUtil;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiErrorElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiFileFactory;
import com.intellij.psi.util.PsiTreeUtil;
import ei.db.EiDbBundle;
import ei.db.ai.ide.RealMethods;
import ei.db.front.AiEdits;
import ei.db.front.NewFile;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/** AI 가 고친 파일 하나를 Moa 가 살펴본 결과. bad 면 사용자가 꼭 봐야 한다. */
record EditState(String text, boolean bad) {
  /**
   * @param before  고치기 전의 글
   * @param line    문법 에러 줄. 없으면 0
   * @param tables  DB 에서 읽은 테이블. 요청에 적혔지만 DB 에 없는 이름이 매퍼 XML 에 그대로 들어갔는지, 새로 쓴 칼럼이 그 테이블에 있는지 본다
   * @param missing 있어야 하는데 고친 뒤에도 없는 필드들
   */
  static EditState of(String name, String before, AiEdits.Result now, int line, NewTables tables, List<String> missing) {
    List<String> out = new ArrayList<>();
    if (line > 0) out.add(EiDbBundle.message("codeflow.new.state.error", line));
    if (now.applied() == 0) out.add(EiDbBundle.message(now.failed().isEmpty() ? "codeflow.new.state.same" : "codeflow.new.state.failed"));
    else if (now.failed().isEmpty()) out.add(EiDbBundle.message("codeflow.new.state.done", now.applied()));
    else out.add(EiDbBundle.message("codeflow.new.state.part", now.applied(), now.failed().size()));
    boolean bad = line > 0 || !now.failed().isEmpty();
    List<String> lost = name.endsWith(".java") ? NewFile.lost(before, now.text()) : List.of();
    if (!lost.isEmpty()) out.add(EiDbBundle.message("codeflow.new.state.lost", String.join(", ", lost)));
    List<String> strange = new ArrayList<>();
    for (String u : tables.unknown()) if (name.endsWith(".xml") && has(now.text(), u) && !has(before, u)) strange.add(u);
    if (name.endsWith(".xml")) for (String c : MapperSqlScan.missing(before, now.text(), tables.columns())) if (!strange.contains(c.substring(c.indexOf('.') + 1))) strange.add(c);
    if (!strange.isEmpty()) out.add(EiDbBundle.message("codeflow.new.state.strange", String.join(", ", strange)));
    if (!missing.isEmpty()) out.add(EiDbBundle.message("codeflow.fix.missing", String.join(", ", missing)));
    return new EditState(String.join(" · ", out), bad || !lost.isEmpty() || !strange.isEmpty() || !missing.isEmpty());
  }

  /** 고친 자바 파일이 새로 부르는, 소스에 없는 메서드를 더한 결과. all 은 같이 고친 파일들의 고친 뒤 글. 뒤 파일이 만드는 메서드도 있어 고칠 때마다 앞 파일도 다시 본다. */
  EditState calls(Project project, String name, String before, String after, List<String> all) {
    if (!name.endsWith(".java") || before.equals(after)) return this;
    List<String> calls = new ArrayList<>();
    for (RealMethods.Invented i : RealMethods.inFile(project, before, after, all)) calls.add(i.call());
    return calls.isEmpty() ? this : new EditState(text + " · " + EiDbBundle.message("codeflow.state.invented", String.join(", ", calls)), true);
  }

  /** 매퍼가 새로 부르는, 그 DB 에 없는 함수를 더한 결과. */
  EditState foreign(List<String> calls) {
    return calls.isEmpty() ? this : new EditState(text + " · " + EiDbBundle.message("codeflow.new.state.strange", String.join(", ", calls)), true);
  }

  /** 새로 쓴, 프로젝트 소스 어디에도 없는 이름을 더한 결과. */
  EditState absent(List<String> names) {
    return names.isEmpty() ? this : new EditState(text + " · " + EiDbBundle.message("ai.act.state.absent", String.join(", ", names)), true);
  }

  EditState doubts(List<String> lines) {
    return lines.isEmpty() ? this : new EditState(text + " · " + String.join(" · ", lines), true);
  }

  /** 컴파일해 보니 남은 에러를 더한 결과. */
  EditState compile(List<String> errors) {
    return errors.isEmpty() ? this : new EditState(text + " · " + EiDbBundle.message("ai.act.state.compile", errors.size(), errors.get(0)), true);
  }

  /** 요청에 적은 유틸을 고친 파일 어디에서도 안 쓴 것을 더한 결과. */
  EditState unused(List<String> utils) {
    return utils.isEmpty() ? this : new EditState(text + " · " + EiDbBundle.message("codeflow.fix.unused", String.join(", ", utils)), true);
  }

  private static boolean has(String text, String name) {
    return Pattern.compile("(?<![\\w$#])" + Pattern.quote(name) + "(?![\\w$#])").matcher(text.toUpperCase(Locale.ROOT)).find();
  }

  /** 자바 · XML 의 첫 문법 에러 줄(1부터). 없거나 볼 수 없는 파일이면 0. */
  static int errorLine(Project project, VirtualFile file, String text) { return errorLine(project, file.getName(), file.getFileType(), text); }

  static int errorLine(Project project, String name, FileType type, String text) {
    if (!name.endsWith(".java") && !name.endsWith(".xml")) return 0;
    return ReadAction.compute(() -> {
      PsiFile f = PsiFileFactory.getInstance(project).createFileFromText(name, type, text);
      PsiErrorElement e = f == null ? null : PsiTreeUtil.findChildOfType(f, PsiErrorElement.class);
      return e == null ? 0 : StringUtil.offsetToLineNumber(text, Math.min(e.getTextOffset(), text.length())) + 1;
    });
  }
}
