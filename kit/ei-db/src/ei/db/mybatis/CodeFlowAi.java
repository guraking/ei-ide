package ei.db.mybatis;

import com.intellij.codeInspection.InspectionManager;
import com.intellij.codeInspection.LocalInspectionTool;
import com.intellij.codeInspection.ProblemDescriptor;
import com.intellij.codeInspection.ProblemDescriptorUtil;
import com.intellij.codeInspection.ProblemsHolder;
import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.fileEditor.FileDocumentManager;
import com.intellij.openapi.fileEditor.OpenFileDescriptor;
import com.intellij.openapi.progress.ProcessCanceledException;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.project.IndexNotReadyException;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.ThrowableComputable;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.pom.Navigatable;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiElementVisitor;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiManager;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.PsiRecursiveElementWalkingVisitor;
import ei.db.EiDbBundle;
import ei.db.Notify;
import ei.db.ai.AiPrompt;
import ei.db.ai.ide.AiChatWindow;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 코드 흐름 창 「AI 로 요약」: 보이는 호출 흐름(나무 글)과 그 경로의 소스(메서드 · 매퍼 문장 · 화면 줄)를 모으고,
 * 위험 구간 검사(SQL 이어 붙이기 · ${ } · 트랜잭션 · 박힌 비밀번호)가 그 경로에서 찾은 곳을 붙여 「AI 대화」 창에 묻는다.
 */
final class CodeFlowAi {
  private CodeFlowAi() {}

  /** 보내는 글 전체 한도(글자). 넘으면 뒤 소스는 이름만 남긴다. */
  private static final int TOTAL_LIMIT = 40_000;
  /** 소스 조각 하나의 한도(글자). */
  private static final int PIECE_LIMIT = 4_000;
  /** 화면 파일은 부르는 줄 앞뒤로 이만큼. */
  private static final int SCREEN_LINES = 12;
  private static final String INDENT = "  ";
  private static final List<String> STATEMENT_ENDS = List.of("</select>", "</insert>", "</update>", "</delete>", "</sql>");
  private static final String XML_EXT = "xml";

  /** 모은 소스 조각과 위험 구간 줄. */
  private record Collected(String outline, List<String> pieces, List<String> risks) {}

  static void summarize(Project project, @Nullable CodeFlow.Item root) {
    if (root == null) {
      Notify.warning(project, EiDbBundle.message("codeflow.ai.empty"));
      return;
    }
    Collected c;
    try {
      c = ProgressManager.getInstance().runProcessWithProgressSynchronously(
          (ThrowableComputable<Collected, RuntimeException>) () -> ReadAction.compute(() -> collect(project, root)),
          EiDbBundle.message("codeflow.ai.reading"), true, project);
    }
    catch (ProcessCanceledException e) {
      return;
    }
    catch (IndexNotReadyException e) {
      Notify.warning(project, EiDbBundle.message("doccomment.dumb"));
      return;
    }
    StringBuilder b = new StringBuilder("[호출 흐름]\n").append(c.outline()).append('\n');
    b.append("[위험 구간]\n");
    if (c.risks().isEmpty()) b.append("(검사에서 찾은 곳 없음)\n");
    for (String r : c.risks()) b.append(r).append('\n');
    b.append('\n');
    for (String piece : c.pieces()) {
      if (b.length() + piece.length() > TOTAL_LIMIT) {
        b.append("…(길어서 뒤 소스는 줄임)\n");
        break;
      }
      b.append(piece).append('\n');
    }
    AiChatWindow.send(project, EiDbBundle.message("codeflow.ai.shown", root.text), AiPrompt.FLOW_QUESTION, b.toString());
  }

  /** 읽기 접근 안에서. 같은 메서드 · 문장은 한 번만 모은다. */
  private static Collected collect(Project project, CodeFlow.Item root) {
    StringBuilder outline = new StringBuilder();
    List<String> pieces = new ArrayList<>();
    List<String> risks = new ArrayList<>();
    Set<Object> seen = new HashSet<>();
    Map<VirtualFile, List<ProblemDescriptor>> dollars = new HashMap<>();
    walk(project, root, 0, outline, pieces, risks, seen, dollars);
    return new Collected(outline.toString(), pieces, risks);
  }

  private static void walk(Project project, CodeFlow.Item item, int depth, StringBuilder outline, List<String> pieces, List<String> risks,
                           Set<Object> seen, Map<VirtualFile, List<ProblemDescriptor>> dollars) {
    ProgressManager.checkCanceled();
    outline.append(INDENT.repeat(depth)).append(item.text);
    if (item.note != null && !item.note.isEmpty()) outline.append("  (").append(item.note).append(')');
    outline.append('\n');
    Navigatable nav = item.nav;
    if (nav instanceof CodeFlow.PsiNav p && p.element() instanceof PsiMethod m && seen.add(m)) {
      PsiFile file = m.getContainingFile();
      pieces.add("[메서드: " + (file == null ? "" : file.getName() + " · ") + item.text + "]\n" + cut(m.getText()));
      if (file != null) javaRisks(project, m, file, risks);
    }
    else if (nav instanceof OpenFileDescriptor d && seen.add(d.getFile().getPath() + ":" + d.getOffset())) {
      VirtualFile vf = d.getFile();
      Document doc = FileDocumentManager.getInstance().getDocument(vf);
      if (doc != null && d.getOffset() >= 0 && d.getOffset() <= doc.getTextLength()) {
        String text = doc.getText();
        if (XML_EXT.equalsIgnoreCase(vf.getExtension())) {
          int end = statementEnd(text, d.getOffset());
          pieces.add("[매퍼 문장: " + item.text + "]\n" + cut(text.substring(d.getOffset(), end)));
          xmlRisks(project, vf, doc, d.getOffset(), end, risks, dollars);
        }
        else {
          int line = doc.getLineNumber(d.getOffset());
          int from = doc.getLineStartOffset(Math.max(0, line - SCREEN_LINES));
          int to = doc.getLineEndOffset(Math.min(doc.getLineCount() - 1, line + SCREEN_LINES));
          pieces.add("[화면: " + item.text + "]\n" + cut(text.substring(from, to)));
        }
      }
    }
    for (CodeFlow.Item k : item.kids) walk(project, k, depth + 1, outline, pieces, risks, seen, dollars);
  }

  /** 매퍼 문장 끝(닫는 태그 뒤). 못 찾으면 글 끝. */
  static int statementEnd(String text, int from) {
    int end = -1;
    for (String close : STATEMENT_ENDS) {
      int at = text.indexOf(close, from);
      if (at >= 0 && (end < 0 || at + close.length() < end)) end = at + close.length();
    }
    return end < 0 ? text.length() : end;
  }

  /** 메서드 안에서 자바 위험 구간 검사(SQL 이어 붙이기 · 트랜잭션 · 박힌 비밀번호)가 찾은 곳. */
  private static void javaRisks(Project project, PsiMethod m, PsiFile file, List<String> risks) {
    ProblemsHolder holder = new ProblemsHolder(InspectionManager.getInstance(project), file, false);
    List<PsiElementVisitor> visitors = new ArrayList<>();
    for (LocalInspectionTool tool : List.of(new RiskSqlInspection(), new RiskTxInspection(), new RiskSecretInspection())) {
      visitors.add(tool.buildVisitor(holder, false));
    }
    m.accept(new PsiRecursiveElementWalkingVisitor() {
      @Override
      public void visitElement(@NotNull PsiElement element) {
        for (PsiElementVisitor v : visitors) element.accept(v);
        super.visitElement(element);
      }
    });
    for (ProblemDescriptor d : holder.getResults()) risks.add(riskLine(file.getName(), d));
  }

  /** 매퍼 파일의 ${ } 검사 결과 중 이 문장 범위 안의 것. 파일마다 한 번만 검사한다. */
  private static void xmlRisks(Project project, VirtualFile vf, Document doc, int from, int to, List<String> risks,
                               Map<VirtualFile, List<ProblemDescriptor>> dollars) {
    List<ProblemDescriptor> found = dollars.get(vf);
    if (found == null) {
      found = new ArrayList<>();
      PsiFile file = PsiManager.getInstance(project).findFile(vf);
      ProblemDescriptor[] r = file == null ? null : new RiskDollarInspection().checkFile(file, InspectionManager.getInstance(project), false);
      if (r != null) found.addAll(List.of(r));
      dollars.put(vf, found);
    }
    for (ProblemDescriptor d : found) {
      PsiElement e = d.getPsiElement();
      int at = e == null ? -1 : e.getTextRange().getStartOffset();
      if (at >= from && at < to && at <= doc.getTextLength()) risks.add(riskLine(vf.getName(), d));
    }
  }

  private static String riskLine(String fileName, ProblemDescriptor d) {
    PsiElement e = d.getPsiElement();
    String message = ProblemDescriptorUtil.renderDescriptionMessage(d, e).replaceAll("<[^>]+>", "");
    return "- " + fileName + " " + (d.getLineNumber() + 1) + "줄: " + message;
  }

  private static String cut(String text) {
    return text.length() <= PIECE_LIMIT ? text : text.substring(0, PIECE_LIMIT) + "\n…(길어서 줄임)";
  }
}
