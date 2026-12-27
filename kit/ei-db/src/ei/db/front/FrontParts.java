package ei.db.front;

import ei.db.front.FrontDoc.Def;
import ei.db.front.FrontDoc.Kind;
import ei.db.front.FrontDoc.Tok;
import ei.db.front.FrontDoc.Type;
import org.jetbrains.annotations.Nullable;

import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/** 컴포넌트 하나가 밖에서 받는 props 와 밖으로 알리는 이벤트. 알 수 없으면 null. IntelliJ 클래스를 쓰지 않는다. */
final class FrontParts {
  private FrontParts() {}

  private static final String MODEL = "modelValue";
  private static final Pattern UNSURE = Pattern.compile("\\bmixins\\b|\\bextends\\s*:|\\bclass\\s+[\\w$]*\\s*extends\\b|@(?:Component|Options)\\b|[{,]\\s*(?:props|emits)\\s*[,}]");

  /** 다른 파일에 적었거나 여기서 읽지 못하는 모양인가. */
  private static boolean unsure(FrontDoc d) { return !d.ext.equals("vue") || !d.includes.isEmpty() || UNSURE.matcher(script(d)).find(); }

  /** Vue 컴포넌트가 받는 props 이름들. 다른 파일의 타입 · mixin 으로 받아 다 알 수 없으면 null. */
  static @Nullable Set<String> props(FrontDoc d) {
    if (unsure(d)) return null;
    Set<String> out = new LinkedHashSet<>(models(d));
    for (int k = 0; k < d.toks.size(); k++) {
      if (d.tok(k).name("defineProps")) {
        Set<String> some = given(d, k + 1, false);
        if (some == null) return null;
        out.addAll(some);
      }
    }
    Def option = option(d, "props");
    if (option != null) {
      Set<String> some = names(d, option.from);
      if (some == null) return null;
      out.addAll(some);
    }
    // 못 읽은 모양으로 적었으면 모르는 것이다.
    return option == null && PROPS.matcher(script(d)).find() ? null : out;
  }

  private static final Pattern PROPS = Pattern.compile("(?<![\\w$.])props\\s*:\\s*[\\[{\\w]");

  /** 알리는 이벤트 이름들. 이름을 변수로 넘기는 곳이 있으면 null. */
  static @Nullable Set<String> emits(FrontDoc d) {
    if (unsure(d)) return null;
    Set<String> out = new LinkedHashSet<>();
    for (String m : models(d)) out.add("update:" + m);
    Set<String> callers = new LinkedHashSet<>(Set.of("$emit", "emit"));
    // setup(props, ctx) 의 ctx 와 setup(props, { emit: fire }) 의 fire.
    String context = "";
    int body = 0;
    for (Def x : d.defs) {
      if (x.kind == Kind.VARIABLE && d.tok(x.from).name("defineEmits")) callers.add(x.name);
      if (!x.name.equals("setup") || x.params.size() < 2) continue;
      context = x.params.get(1).name();
      body = x.body;
      for (Map.Entry<String, String> e : x.params.get(1).keys().entrySet()) if (e.getValue().equals("emit")) callers.add(e.getKey());
    }
    boolean told = option(d, "emits") != null;
    boolean handed = false;
    for (int k = 0; k < d.toks.size(); k++) {
      // useSave(emit) · useSave(ctx.emit) · useSave(ctx): 받은 함수가 무엇을 알리는지 여기서는 모른다.
      int first = callers.contains(d.tok(k).text()) && d.tok(k - 1).is(".") ? k - 2 : k;
      if (d.tok(k).name() && (callers.contains(d.tok(k).text()) || k > body && d.tok(k).name(context)) && (d.tok(first - 1).is("(") || d.tok(first - 1).is(",")) && (d.tok(k + 1).is(")") || d.tok(k + 1).is(","))) handed = true;
      if (d.tok(k).name("defineEmits")) {
        told = true;
        Set<String> some = given(d, k + 1, true);
        if (some == null) return null;
        out.addAll(some);
      }
      else if (d.tok(k).name() && callers.contains(d.tok(k).text()) && d.tok(k + 1).is("(")) {
        if (d.tok(k + 2).type() != Type.STRING || !d.tok(k + 3).is(",") && !d.tok(k + 3).is(")")) return null;
        out.add(d.tok(k + 2).text());
      }
    }
    Def option = option(d, "emits");
    if (option != null) {
      Set<String> some = names(d, option.from);
      if (some == null) return null;
      out.addAll(some);
    }
    if (handed && !told) return null;
    java.util.regex.Matcher m = EMIT.matcher(d.text);
    while (m.find()) {
      if (m.group(1) == null) return null;
      out.add(m.group(1));
    }
    return out;
  }

  private static final Pattern EMIT = Pattern.compile("\\$emit\\(\\s*(?:['\"]([^'\"]+)['\"](?=\\s*[,)]))?");

  /** defineModel 로 받는 이름들. */
  static Set<String> models(FrontDoc d) {
    Set<String> out = new LinkedHashSet<>();
    for (int k = 0; k < d.toks.size(); k++) {
      if (!d.tok(k).name("defineModel")) continue;
      int open = k + 1;
      while (open < d.toks.size() && open < k + 60 && !d.tok(open).is("(")) open++;
      out.add(d.tok(open + 1).type() == Type.STRING ? d.tok(open + 1).text() : MODEL);
    }
    return out;
  }

  /** 받지 않은 속성을 안쪽 요소로 그대로 넘기는가. */
  static boolean passes(FrontDoc d) { return d.text.contains("$attrs") || d.text.contains("useAttrs") || d.text.contains("$listeners"); }

  static String script(FrontDoc d) {
    StringBuilder b = new StringBuilder();
    for (int[] s : d.scripts) b.append(d.text, s[0], s[1]).append('\n');
    return b.toString();
  }

  private static @Nullable Def option(FrontDoc d, String name) {
    for (Def x : d.defs) {
      if (x.kind != Kind.PROPERTY || !x.name.equals(name)) continue;
      Def p = x.parent;
      if (p == null || p.kind == Kind.DEFAULT || p.parent == null && d.exportNames.containsValue(p.name)) return x;
    }
    return null;
  }

  /** defineProps · defineEmits 뒤의 (…) 나 &lt;…&gt; 에 적은 이름들. */
  private static @Nullable Set<String> given(FrontDoc d, int at, boolean calls) {
    if (d.tok(at).is("(")) return d.pair[at] == at + 1 ? Set.of() : names(d, at + 1);
    if (!d.tok(at).is("<")) return null;
    int k = at + 1;
    if (d.tok(k).name() && d.tok(k + 1).is(">")) {
      int body = type(d, d.tok(k).text());
      if (body < 0) return null;
      k = body;
    }
    if (!d.tok(k).is("{") || d.pair[k] < 0 || d.tok(d.pair[k] + 1).is("&")) return null;
    return members(d, k, calls);
  }

  /** 이 파일의 interface X { … } · type X = { … } 의 「{」. 이어받거나 없으면 -1. */
  private static int type(FrontDoc d, String name) {
    for (int k = 0; k < d.toks.size(); k++) {
      if (!d.tok(k).name("interface") && !d.tok(k).name("type") || !d.tok(k + 1).name(name)) continue;
      int open = d.tok(k + 2).is("=") ? k + 3 : k + 2;
      return d.tok(open).is("{") && d.pair[open] > 0 && !d.tok(d.pair[open] + 1).is("&") ? open : -1;
    }
    return -1;
  }

  /** 타입 { a: string; b?: number } 의 이름들. calls 면 { (e: 'a', v: X): void } 의 이벤트 이름도. */
  private static Set<String> members(FrontDoc d, int open, boolean calls) {
    Set<String> out = new LinkedHashSet<>();
    boolean head = true;
    for (int k = open + 1; k < d.pair[open]; k++) {
      Tok t = d.tok(k);
      if (t.is(";") || t.is(",")) {
        head = true;
        continue;
      }
      if (head || d.newLineBefore(k) && !t.is("|") && !d.tok(k - 1).is("|") && !d.tok(k - 1).is(":")) {
        if (calls && t.is("(") && d.pair[k] > 0) for (int n = k + 1; n < d.pair[k] && !d.tok(n).is(","); n++) if (d.tok(n).type() == Type.STRING) out.add(d.tok(n).text());
        if (t.name("readonly") && d.tok(k + 1).name()) {
          head = true;
          continue;
        }
        if (t.name() || t.type() == Type.STRING) out.add(t.text());
      }
      head = false;
      if (d.pair[k] > k) k = d.pair[k];
    }
    return out;
  }

  /** ['a', 'b'] 나 { a: …, b: … } 의 이름들. 펼친 것(...)이나 변수면 null. */
  private static @Nullable Set<String> names(FrontDoc d, int at) {
    Tok t = d.tok(at);
    if (!t.is("[") && !t.is("{") || d.pair[at] < 0) return null;
    Set<String> out = new LinkedHashSet<>();
    for (int[] r : d.split(at + 1, d.pair[at], ",")) {
      Tok n = d.tok(r[0]);
      if (n.type() != Type.STRING && !(n.name() && t.is("{"))) return null;
      out.add(n.text());
    }
    return out;
  }
}
