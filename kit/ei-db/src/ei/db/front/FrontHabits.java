package ei.db.front;

import ei.db.front.FrontDoc.Attr;
import ei.db.front.FrontDoc.Def;
import ei.db.front.FrontDoc.Import;
import ei.db.front.FrontDoc.Kind;
import ei.db.front.FrontDoc.Param;
import ei.db.front.FrontDoc.Tag;
import ei.db.front.FrontDoc.Tok;
import ei.db.front.FrontDoc.Type;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/** 에러 없이 화면만 틀리는 Vue · React 실수: .value · await · key 를 빠뜨린 것, props · state 를 바로 바꾸는 것. IntelliJ 클래스를 쓰지 않는다. */
final class FrontHabits {
  private FrontHabits() {}

  static final String VALUE = ".value 없이 쓴 ref: ";
  static final String AWAIT = "await 없이 결과를 쓴 호출: ";
  static final String PROPS = "props 를 직접 바꾼다: ";
  static final String STATE = "state 를 직접 바꾼다: ";
  static final String KEY = "key 가 없는 반복: ";

  private static final Set<String> REFS = Set.of("ref", "shallowRef", "computed", "toRef", "customRef", "useTemplateRef", "defineModel");
  /** ref 자신이 가진 것. */
  private static final Set<String> OF_REF = Set.of("value", "effect", "dep");
  private static final Set<String> SETS = Set.of("=", "+=", "-=", "*=", "/=", "++", "--", "??=", "||=", "&&=");
  private static final Set<String> COMPARES = Set.of("===", "!==", "==", "!=");
  private static final Set<String> LITERALS = Set.of("true", "false", "null", "undefined");
  private static final Set<String> OF_PROMISE = Set.of("then", "catch", "finally");
  /** 배열을 그 자리에서 바꾸는 메서드. */
  private static final Set<String> MUTATES = Set.of("push", "pop", "shift", "unshift", "splice", "sort", "reverse", "fill");
  private static final Set<String> STATES = Set.of("useState", "useReducer");
  private static final Set<String> BLOCKS = Set.of("if", "for", "while", "switch");

  /** 종류 → 찾은 것들. promises 는 다른 파일에서 확인한, 기다려야 하는 함수들(이 파일에서 부르는 이름). */
  static Map<String, Set<String>> of(FrontDoc d, Set<String> promises) {
    Map<String, Set<String>> out = new LinkedHashMap<>();
    Set<String> bound = bound(d);
    out.put(VALUE, values(d, bound));
    out.put(AWAIT, awaits(d, bound, promises));
    out.put(PROPS, props(d, bound));
    out.put(STATE, states(d, bound));
    out.put(KEY, keys(d));
    return out;
  }

  /** 함수의 파라미터 · 반복문의 변수처럼, 그 안에서만 다른 뜻인 이름들. */
  private static Set<String> bound(FrontDoc d) {
    Set<String> out = new LinkedHashSet<>();
    for (Def x : d.defs) for (Param p : x.params) {
      out.add(p.name());
      out.addAll(p.keys().keySet());
    }
    for (int k = 0; k < d.toks.size(); k++) {
      if (d.tok(k).name() && d.tok(k + 1).is("=>")) out.add(d.tok(k).text());
      if (d.tok(k).name("for") && d.tok(k + 1).is("(") && d.pair[k + 1] > 0) for (int n = k + 2; n < d.pair[k + 1] && !d.tok(n).name("of") && !d.tok(n).name("in") && !d.tok(n).is("="); n++) if (d.tok(n).name()) out.add(d.tok(n).text());
      int end = d.tok(k).is("(") ? d.pair[k] : -1;
      if (end < 0 || BLOCKS.contains(d.tok(k - 1).text()) || !d.tok(end + 1).is("=>") && !d.tok(end + 1).is("{") && !d.tok(end + 1).is(":")) continue;
      for (int n = k + 1; n < end; n++) if (d.tok(n).name() && !d.tok(n + 1).is("(")) out.add(d.tok(n).text());
    }
    return out;
  }

  /** 한 번만 선언했고 안쪽에서 다른 뜻으로 쓰지 않는 이름인가. */
  private static boolean alone(FrontDoc d, Set<String> bound, String name) {
    int n = 0;
    for (Def x : d.defs) if (x.name.equals(name) && x.kind != Kind.PROPERTY && x.kind != Kind.ASSIGNED) n++;
    return n == 1 && !bound.contains(name);
  }

  private static boolean plain(FrontDoc d, int k) { return !d.tok(k - 1).is(".") && !d.tok(k - 1).is("?."); }

  /** 선언 · 기본값 자리가 아니라 다시 넣는 자리인가. */
  private static boolean sets(FrontDoc d, int k) {
    Tok before = d.tok(k - 1);
    // <Popup open={open}> 의 open 은 어트리뷰트 이름이다.
    if (d.attributes.contains(d.tok(k).from())) return false;
    if (before.is("++") || before.is("--")) return true;
    return SETS.contains(d.tok(k + 1).text()) && d.tok(k + 1).type() == Type.PUNCT && !before.name("const") && !before.name("let") && !before.name("var") && !before.is("{") && !before.is(",");
  }

  // ---------------------------------------------------------------- ref

  private static Set<String> values(FrontDoc d, Set<String> bound) {
    Set<String> refs = new LinkedHashSet<>();
    for (Def x : d.defs) {
      Tok made = d.tok(x.from);
      if (x.kind != Kind.VARIABLE || x.key != null || !d.tok(x.nameTok - 1).name("const") || !made.name() || !REFS.contains(made.text()) || !alone(d, bound, x.name)) continue;
      Import in = d.imports.get(made.text());
      if (in == null ? !d.ext.equals("vue") : !in.spec().contains("vue")) continue;
      int open = x.from + 1;
      while (open < x.to && !d.tok(open).is("(")) open++;
      if (open < x.to && d.pair[open] == x.to - 1) refs.add(x.name);
    }
    Set<String> out = new LinkedHashSet<>();
    for (int k = 0; k < d.toks.size() && !refs.isEmpty(); k++) {
      String n = d.tok(k).name() ? d.tok(k).text() : "";
      if (!refs.contains(n) || !plain(d, k)) continue;
      Tok next = d.tok(k + 1);
      Tok before = d.tok(k - 1);
      if (sets(d, k)) out.add(n + " " + (SETS.contains(next.text()) ? next.text() : before.text()));
      else if ((next.is(".") || next.is("?.")) && d.tok(k + 2).name() && !OF_REF.contains(d.tok(k + 2).text()) && !d.tok(k + 2).text().startsWith("_")) out.add(n + "." + d.tok(k + 2).text());
      else if (next.type() == Type.PUNCT && COMPARES.contains(next.text()) && (d.tok(k + 2).type() == Type.NUMBER || d.tok(k + 2).type() == Type.STRING || LITERALS.contains(d.tok(k + 2).text()))) out.add(n + " " + next.text());
      else if (before.is("!") && !next.is(".") && !next.is("?.") && !next.is("!") && !next.is("(") && !next.is("[")) out.add("!" + n);
      else if (before.is("(") && d.tok(k - 2).name("if") && (next.is(")") || next.is("&&") || next.is("||"))) out.add("if (" + n + ")");
    }
    return out;
  }

  // ---------------------------------------------------------------- await

  private static Set<String> awaits(FrontDoc d, Set<String> bound, Set<String> promises) {
    Set<String> late = new LinkedHashSet<>(promises);
    for (Def x : d.defs) {
      boolean async = x.function && (d.tok(x.from).name("async") || d.tok(x.nameTok - 1).name("async") || d.tok(x.nameTok - 1).name("function") && d.tok(x.nameTok - 2).name("async"));
      if (async && x.kind != Kind.PROPERTY && x.kind != Kind.DEFAULT) late.add(x.kind == Kind.METHOD ? "this." + x.name : x.name);
    }
    late.removeIf(n -> n.indexOf('.') < 0 && (bound.contains(n) || d.defs.stream().filter(x -> x.name.equals(n) && x.kind != Kind.PROPERTY && x.kind != Kind.METHOD).count() > 1));
    // Nuxt · Query 의 use… 는 기다리지 않고도 쓴다.
    late.removeIf(n -> n.substring(n.lastIndexOf('.') + 1).startsWith("use"));
    Set<String> out = new LinkedHashSet<>();
    for (int k = 1; k < d.toks.size() && !late.isEmpty(); k++) {
      if (!d.tok(k).is("(") || d.pair[k] < 0 || !d.tok(k - 1).name()) continue;
      int start = k - 1;
      StringBuilder callee = new StringBuilder(d.tok(k - 1).text());
      while (d.tok(start - 1).is(".") && d.tok(start - 2).name()) {
        start -= 2;
        callee.insert(0, d.tok(start).text() + ".");
      }
      String name = callee.toString();
      if (!late.contains(name) || !plain(d, start)) continue;
      Tok before = d.tok(start - 1);
      Tok next = d.tok(d.pair[k] + 1);
      if (before.name("await") || before.name("function")) continue;
      if (next.is(".") || next.is("?.")) {
        if (!OF_PROMISE.contains(d.tok(d.pair[k] + 2).text())) out.add(name + "()." + d.tok(d.pair[k] + 2).text());
      }
      else if (before.is("=") && (d.tok(start - 2).is("}") && d.pair[start - 2] > 0 && declares(d.tok(d.pair[start - 2] - 1)) || d.tok(start - 2).name("value") && d.tok(start - 3).is("."))) out.add(name + "()");
      else if (before.is("=") && d.tok(start - 2).name() && declares(d.tok(start - 3)) && opened(d, start - 2)) out.add(name + "()");
    }
    return out;
  }

  private static boolean declares(Tok t) { return t.name("const") || t.name("let") || t.name("var"); }

  /** at 에서 만든 변수를 같은 블록에서 기다리지 않고 「변수.필드」 로 쓰는가. */
  private static boolean opened(FrontDoc d, int at) {
    String name = d.tok(at).text();
    int end = d.outer[at] >= 0 && d.pair[d.outer[at]] > 0 ? d.pair[d.outer[at]] : d.toks.size();
    boolean uses = false;
    for (int k = at + 1; k < end; k++) {
      if (!d.tok(k).name(name) || !plain(d, k)) continue;
      if (d.tok(k - 1).name("await") || d.tok(k + 1).is("=")) return false;
      if ((d.tok(k + 1).is(".") || d.tok(k + 1).is("?.")) && !OF_PROMISE.contains(d.tok(k + 2).text())) uses = true;
    }
    return uses;
  }

  // ---------------------------------------------------------------- props · state

  private static Set<String> props(FrontDoc d, Set<String> bound) {
    Set<String> out = new LinkedHashSet<>();
    Set<String> holders = new LinkedHashSet<>();
    List<Def> takers = new ArrayList<>();
    for (Def x : d.defs) {
      if (x.kind == Kind.VARIABLE && x.key == null && (d.tok(x.from).name("defineProps") || d.tok(x.from).name("withDefaults")) && alone(d, bound, x.name)) holders.add(x.name);
      if (x.function && !x.params.isEmpty() && x.params.get(0).name().equals("props") && (x.name.equals("setup") || !d.tags.isEmpty() && !d.page && Character.isUpperCase(x.name.charAt(0)))) takers.add(x);
    }
    Set<String> given = FrontParts.props(d);
    for (int k = 0; k < d.toks.size(); k++) {
      Tok t = d.tok(k);
      if (!t.name() || !plain(d, k) || !d.tok(k + 1).is(".") || !d.tok(k + 2).name()) continue;
      boolean mine = t.name("this") && given != null && given.contains(d.tok(k + 2).text());
      int at = k;
      boolean taken = t.name("props") && takers.stream().anyMatch(x -> x.contains(at)) && d.defs.stream().noneMatch(x -> x.kind == Kind.VARIABLE && x.name.equals("props"));
      if ((mine || taken || holders.contains(t.text())) && (SETS.contains(d.tok(k + 3).text()) && d.tok(k + 3).type() == Type.PUNCT || d.tok(k - 1).is("++") || d.tok(k - 1).is("--"))) out.add(t.text() + "." + d.tok(k + 2).text());
    }
    if (!d.ext.equals("vue") || given == null) return out;
    for (Tag t : d.tags) for (Attr a : t.attrs()) {
      String v = a.value().strip();
      if (a.name().startsWith("v-model") && given.contains(v) && !FrontParts.models(d).contains(v) && d.defs.stream().noneMatch(x -> x.name.equals(v) && x.kind == Kind.VARIABLE)) out.add("v-model=\"" + v + "\"");
    }
    return out;
  }

  private static Set<String> states(FrontDoc d, Set<String> bound) {
    Set<String> names = new LinkedHashSet<>();
    for (Def x : d.defs) {
      boolean made = STATES.contains(d.tok(x.from).text()) || d.tok(x.from + 1).is(".") && STATES.contains(d.tok(x.from + 2).text());
      if (x.kind == Kind.VARIABLE && "".equals(x.key) && made && d.tok(x.nameTok - 1).is("[") && alone(d, bound, x.name)) names.add(x.name);
    }
    Set<String> out = new LinkedHashSet<>();
    for (int k = 0; k < d.toks.size() && !names.isEmpty(); k++) {
      String n = d.tok(k).name() ? d.tok(k).text() : "";
      if (!names.contains(n) || !plain(d, k) || d.tok(k - 1).is("...")) continue;
      if (sets(d, k)) out.add(n + " =");
      else {
        // rows[0].status = · rows.items.push( 처럼 안쪽을 고치는 것.
        int at = k + 1;
        while (true) {
          if (d.tok(at).is("[") && d.pair[at] > 0) at = d.pair[at] + 1;
          else if (d.tok(at).is(".") && d.tok(at + 1).name() && !d.tok(at + 2).is("(")) at += 2;
          else break;
        }
        String of = d.text.substring(d.tok(k).from(), d.tok(at - 1).to());
        if (d.tok(at).is(".") && MUTATES.contains(d.tok(at + 1).text()) && d.tok(at + 2).is("(")) out.add(of + "." + d.tok(at + 1).text() + "()");
        else if (at > k + 1 && d.tok(at).type() == Type.PUNCT && SETS.contains(d.tok(at).text())) out.add(of + " =");
      }
    }
    return out;
  }

  // ---------------------------------------------------------------- key

  private static final Pattern KEYED = Pattern.compile("(?::|v-bind:)?key|v-bind");

  private static Set<String> keys(FrontDoc d) {
    Set<String> out = new LinkedHashSet<>();
    if (d.ext.equals("vue")) {
      for (Tag t : d.tags) {
        // <template v-for> 의 key 는 안쪽에 있을 수 있다.
        String each = t.attr("v-for");
        if (each != null && !t.name().equals("template") && t.attrs().stream().noneMatch(a -> KEYED.matcher(a.name()).matches())) out.add("<" + t.name() + " v-for=\"" + each.strip().replaceAll("\\s+", " ") + "\">");
      }
      return out;
    }
    if (d.page || d.tags.isEmpty()) return out;
    for (int k = 1; k < d.toks.size(); k++) {
      if (!d.tok(k).name("map") || !d.tok(k - 1).is(".") || !d.tok(k + 1).is("(") || d.pair[k + 1] < 0 || d.tok(k - 2).name("Children")) continue;
      int arrow = d.arrow(k + 2, d.pair[k + 1]);
      if (arrow < 0) continue;
      int at = first(d, arrow + 1, d.pair[k + 1]);
      if (at < 0) continue;
      String of = d.tok(k - 2).name() ? d.tok(k - 2).text() + ".map" : "map";
      if (d.tok(at + 1).is(">")) out.add(of + " <>");
      Tag t = null;
      for (Tag x : d.tags) if (x.from() == d.tok(at).from()) t = x;
      if (t != null && t.attr("key") == null && !d.text.substring(t.from(), t.openEnd()).contains("{...")) out.add(of + " <" + t.name() + ">");
    }
    return out;
  }

  /** 화살표 뒤에서 돌려주는 요소의 「&lt;」. 요소를 바로 돌려주지 않으면 -1. */
  private static int first(FrontDoc d, int from, int to) {
    int k = from;
    if (d.tok(k).is("{") && d.pair[k] > 0) {
      int end = d.pair[k];
      for (k = k + 1; k < end && !d.tok(k).name("return"); k++) if (d.pair[k] > k) k = d.pair[k];
      if (k >= end) return -1;
      k++;
    }
    while (d.tok(k).is("(")) k++;
    return k < to && d.tok(k).is("<") ? k : -1;
  }

}
