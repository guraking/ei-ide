package ei.db.mybatis;

import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.openapi.vfs.VirtualFileSystem;
import ei.db.front.FrontFlow;

import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 같이 고친 파일이 주는 이름과 새 파일 자리 점검. */
public final class AnswerLinksCheck {
  private static final String VUE = "<template>\n  <td>{{ fnDate(day) }}</td>\n</template>\n<script>\nexport default {\n  data() {\n    return { day: '' }\n  }\n}\n</script>\n";
  private static final String USES = VUE.replace("</td>", " {{ fnMoney(1) }}</td>");
  private static final String MIXIN = "export default {\n  methods: {\n    fnDate(v) {\n      return v\n    }\n  }\n}\n";
  private static final String MAIN = "import Vue from 'vue'\nimport common from './common'\nVue.mixin(common)\n";
  private static final String API = "export function getOrders() {\n  return 1\n}\n";

  public static void main(String[] args) {
    supplied();
    places();
    System.out.println("AnswerLinksCheck 통과");
  }

  /** 같은 답이나 계획에서 전역 mixin · prototype 에 더한 이름은 주는 것이고, 같이 고친 파일이 쓰기만 하는 이름은 아니다. */
  private static void supplied() {
    Map<String, String> disk = Map.of("/p/src/main.js", MAIN, "/p/src/common.js", MIXIN, "/p/src/A.vue", VUE, "/p/src/B.vue", VUE, "/p/src/api.js", API);
    List<String> lost = AnswerLoss.of("A.vue", VUE, USES);
    eq(lost.size(), 1);
    eq(left(disk, Map.of(), "/p/src/A.vue", lost), lost);
    for (String path : List.of("/p/src/A.vue", "")) {
      eq(left(disk, Map.of("/p/src/A.vue", USES, "/p/src/common.js", MIXIN.replace("    fnDate(v) {", "    fnMoney(v) {\n      return v\n    },\n    fnDate(v) {")), path, lost), List.of());
      eq(left(disk, Map.of("/p/src/A.vue", USES, "/p/src/main.js", MAIN + "Vue.prototype.fnMoney = v => v\n"), path, lost), List.of());
      eq(left(disk, Map.of("/p/src/A.vue", USES, "/p/src/B.vue", USES, "/p/src/X.java", "class X { void fnMoney(int v) {} }"), path, lost), lost);
    }
    String calls = API.replace("  return 1", "  saveLog(1)\n  return 1");
    List<String> undeclared = AnswerLoss.of("api.js", API, calls);
    eq(undeclared.size(), 1);
    eq(left(disk, Map.of("/p/src/api.js", calls, "/p/src/main.js", MAIN + "saveLog(2)\n"), "", undeclared), undeclared);
  }

  private static List<String> left(Map<String, String> disk, Map<String, String> changed, String path, List<String> lines) { return AnswerLinks.unsupplied(new Disk(disk), changed, path, lines); }

  /** 새 파일은 적은 폴더가 가장 깊게까지 있는 곳에 둔다. 앞의 것이 프로젝트 폴더다. */
  private static void places() {
    Dir w = new Dir(null, "w").with("src/main/java").with("frontend/src/views/order");
    eq(place("src/views/order", w, w.at("frontend")), "/w/frontend");
    eq(place("src/main/java/a", w, w.at("frontend")), "/w");
    eq(place("frontend/src/views", w, w.at("frontend")), "/w");
    eq(place("docs", w, w.at("frontend")), "/w");
    // 이름이 같은 폴더가 안에 있으면 안의 것이다.
    Dir shop = new Dir(new Dir(null, "r"), "shop").with("src/main").with("shop/src/views");
    eq(place("shop/src/main", shop, shop.at("shop")), "/r/shop");
    eq(place("shop/shop/src/views", shop, shop.at("shop")), "/r");
  }

  private static String place(String path, VirtualFile... roots) { return SourceFinder.deepest(new ArrayList<>(List.of(roots)), path.split("/")).getPath(); }

  private static final class Disk implements FrontFlow.Files {
    private final Map<String, String> texts;
    Disk(Map<String, String> texts) { this.texts = texts; }
    @Override public String text(String path) { return texts.get(path); }
    @Override public Collection<String> all() { return texts.keySet(); }
    @Override public Collection<String> withWord(String word) { return texts.keySet().stream().filter(p -> FlowRules.hasWord(texts.get(p), word)).toList(); }
    @Override public List<String> aliases(String from, String spec) { return List.of(); }
    @Override public Map<String, String> extras() { return Map.of(); }
    @Override public void check() {}
  }

  /** 메모리에만 있는 폴더. */
  private static final class Dir extends VirtualFile {
    private final Dir parent;
    private final String name;
    private final Map<String, Dir> kids = new HashMap<>();
    Dir(Dir parent, String name) {
      this.parent = parent;
      this.name = name;
      if (parent != null) parent.kids.put(name, this);
    }
    Dir with(String path) {
      Dir d = this;
      for (String n : path.split("/")) d = d.kids.containsKey(n) ? d.kids.get(n) : new Dir(d, n);
      return this;
    }
    Dir at(String kid) { return kids.get(kid); }
    @Override public String getName() { return name; }
    @Override public VirtualFileSystem getFileSystem() { throw new UnsupportedOperationException(); }
    @Override public String getPath() { return (parent == null ? "" : parent.getPath()) + "/" + name; }
    @Override public boolean isWritable() { return false; }
    @Override public boolean isDirectory() { return true; }
    @Override public boolean isValid() { return true; }
    @Override public VirtualFile getParent() { return parent; }
    @Override public VirtualFile[] getChildren() { return kids.values().toArray(VirtualFile[]::new); }
    @Override public VirtualFile findChild(String kid) { return kids.get(kid); }
    @Override public OutputStream getOutputStream(Object requestor, long modified, long time) { throw new UnsupportedOperationException(); }
    @Override public byte[] contentsToByteArray() { return new byte[0]; }
    @Override public long getTimeStamp() { return 0; }
    @Override public long getLength() { return 0; }
    @Override public void refresh(boolean async, boolean recursive, Runnable after) {}
    @Override public InputStream getInputStream() { throw new UnsupportedOperationException(); }
  }

  private static void eq(Object got, Object want) { if (!java.util.Objects.equals(got, want)) throw new AssertionError("got=" + got + "\nwant=" + want); }
}
