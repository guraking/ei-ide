package ei.db.front;

import ei.db.front.FrontDoc.Attr;
import ei.db.front.FrontDoc.Def;
import ei.db.front.FrontDoc.Import;
import ei.db.front.FrontDoc.Kind;
import ei.db.front.FrontDoc.Param;
import ei.db.front.FrontDoc.Tag;
import ei.db.front.FrontDoc.Tok;
import ei.db.front.FrontDoc.Type;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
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
  /** 필드마다 ref 로 바꾼 객체를 주는 것. */
  private static final Set<String> REFS_OF = Set.of("storeToRefs", "toRefs");
  private static final Pattern NAME = Pattern.compile("[\\w$]+");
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
  /** 뒤의 「{」 가 문장 블록인 이름. */
  private static final Set<String> HEADS = Set.of("try", "catch", "else", "finally", "do");
  /** 화면 요소 · ref 를 받아 안쪽을 바꾸는 것은 맞다. */
  private static final Set<String> OF_ELEMENT = Set.of("current", "value", "style", "classList", "className", "dataset", "scrollTop", "scrollLeft", "href", "innerHTML", "textContent");
  /** push 가 있지만 배열이 아닌 것: 라우터와 폼 라이브러리의 fields. */
  private static final Set<String> NOT_ARRAY = Set.of("history", "router", "navigation", "fields");

  /** 종류 → 찾은 것들. promises 는 다른 파일에서 확인한, 기다려야 하는 함수들(이 파일에서 부르는 이름). */
  static Map<String, Set<String>> of(FrontDoc d, Set<String> promises) {
    Map<String, Set<String>> out = new LinkedHashMap<>();
    Set<String> bound = bound(d, 0, d.toks.size());
    out.put(VALUE, values(d, bound));
    out.put(AWAIT, awaits(d, bound, promises));
    out.put(PROPS, props(d, bound));
    out.put(STATE, states(d, bound));
    out.put(KEY, keys(d));
    return out;
  }

  /** from~to 에서 함수의 파라미터 · 반복문의 변수처럼, 그 안에서만 다른 뜻인 이름들. */
  private static Set<String> bound(FrontDoc d, int from, int to) {
    Set<String> out = new LinkedHashSet<>();
    for (Def x : d.defs) if (x.nameTok >= from && x.nameTok < to) for (Param p : x.params) {
      out.add(p.name());
      out.addAll(p.keys().keySet());
    }
    for (int k = from; k < to; k++) {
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
    return stepped(d, k) || sign(d, k + 1) && !before.name("const") && !before.name("let") && !before.name("var") && !(before.is("{") && !block(d, k - 1)) && !before.is(",");
  }

  /** ++rows 인가. 앞줄 끝의 n++ 는 그 줄의 것이다. */
  private static boolean stepped(FrontDoc d, int k) { return (d.tok(k - 1).is("++") || d.tok(k - 1).is("--")) && !d.newLineBefore(k); }

  /** at 이 = · += · ++ 처럼 앞의 것을 바꾸는 기호인가. 다음 줄 앞의 ++n 은 아니다. */
  private static boolean sign(FrontDoc d, int at) {
    Tok t = d.tok(at);
    return t.type() == Type.PUNCT && SETS.contains(t.text()) && !((t.is("++") || t.is("--")) && d.newLineBefore(at));
  }

  /** 구조 분해나 객체가 아니라 문장이 드는 「{」 인가. */
  private static boolean block(FrontDoc d, int open) {
    Tok p = d.tok(open - 1);
    return p.is(")") || p.is("=>") || p.name() && HEADS.contains(p.text()) || d.defs.stream().anyMatch(x -> x.function && x.body == open);
  }

  // ---------------------------------------------------------------- ref

  private static Set<String> values(FrontDoc d, Set<String> bound) {
    Set<String> refs = new LinkedHashSet<>();
    for (Def x : d.defs) {
      Tok made = d.tok(x.from);
      // const { rows } = storeToRefs(store) 의 rows 도 ref 다. ...rest 와 안쪽까지 나눠 받은 것은 아니다.
      boolean taken = x.key != null && NAME.matcher(x.key).matches() && !d.text.substring(d.tok(x.nameTok).from(), made.from()).contains("...");
      if (x.kind != Kind.VARIABLE || !d.tok(x.nameTok - 1).name("const") || !made.name() || !(x.key == null ? REFS : taken ? REFS_OF : Set.of()).contains(made.text()) || !alone(d, bound, x.name)) continue;
      Import in = d.imports.get(made.text());
      if (in == null ? !d.ext.equals("vue") : !in.spec().contains("vue") && !in.spec().equals("pinia")) continue;
      int open = x.from + 1;
      while (open < x.to && !d.tok(open).is("(")) open++;
      if (open < x.to && d.pair[open] == x.to - 1) refs.add(x.name);
    }
    Set<String> out = new LinkedHashSet<>();
    raw(d, refs, out);
    return out;
  }

  /** refs 의 이름을 .value 없이 쓴 곳들. `${ … }` 안도 본다. */
  private static void raw(FrontDoc d, Set<String> refs, Set<String> out) {
    for (int k = 0; k < d.toks.size() && !refs.isEmpty(); k++) {
      if (d.tok(k).parts() != null) for (Object p : d.tok(k).parts()) if (p instanceof List<?> l && !l.isEmpty() && l.get(0) instanceof Tok from && l.get(l.size() - 1) instanceof Tok to) {
        FrontDoc in = FrontDoc.of("a.ts", d.text.substring(from.from(), to.to()));
        Set<String> some = new LinkedHashSet<>(refs);
        some.removeAll(bound(in, 0, in.toks.size()));
        for (Def x : in.defs) if (x.kind == Kind.VARIABLE) some.remove(x.name);
        // 태그를 붙인 css`${ref}` 는 그 함수가 ref 를 받는다.
        if (l.size() == 1 && from.name() && some.contains(from.text()) && !(d.tok(k - 1).name() && d.tok(k - 1).to() == d.tok(k).from())) out.add("${" + from.text() + "}");
        raw(in, some, out);
      }
      String n = d.tok(k).name() ? d.tok(k).text() : "";
      if (!refs.contains(n) || !plain(d, k)) continue;
      Tok next = d.tok(k + 1);
      Tok before = d.tok(k - 1);
      if (sets(d, k)) out.add(n + " " + (SETS.contains(next.text()) ? next.text() : before.text()));
      else if ((next.is(".") || next.is("?.")) && d.tok(k + 2).name() && !OF_REF.contains(d.tok(k + 2).text()) && !d.tok(k + 2).text().startsWith("_")) out.add(n + "." + d.tok(k + 2).text());
      else if (next.type() == Type.PUNCT && COMPARES.contains(next.text()) && (d.tok(k + 2).type() == Type.NUMBER || d.tok(k + 2).type() == Type.STRING || LITERALS.contains(d.tok(k + 2).text()))) out.add(n + " " + next.text());
      else if (before.is("!") && !next.is(".") && !next.is("?.") && !next.is("!") && !next.is("(") && !next.is("[")) out.add("!" + n);
      else if (before.is("(") && d.tok(k - 2).name("if") && (next.is(")") || next.is("&&") || next.is("||"))) out.add("if (" + n + ")");
      else if (before.is("...") && !next.is(".") && !next.is("?.") && !next.is("(") && !next.is("[")) out.add("..." + n);
      else if ((before.name("of") || before.name("in")) && next.is(")") && d.tok(d.outer[k] - 1).name("for")) out.add(before.text() + " " + n);
      // typeof rows['value'] 는 타입이다.
      else if (next.is("[") && !d.newLineBefore(k + 1) && !before.name("typeof") && !OF_REF.contains(d.tok(k + 2).text())) out.add(n + "[]");
    }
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
    if (late.isEmpty()) return out;
    Set<String> keeps = keeps(d);
    for (int k = 1; k < d.toks.size(); k++) {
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
      else if (before.is("=") && d.tok(start - 2).name() && declares(d.tok(start - 3)) && opened(d, start - 2, keeps)) out.add(name + "()");
      else if (kept(d, start, d.pair[k], keeps)) out.add(name + "()");
    }
    return out;
  }

  private static boolean declares(Tok t) { return t.name("const") || t.name("let") || t.name("var"); }

  /** 값을 그대로 담는 곳들: useState 의 setter 이름과 「this.data 의 필드」. Promise 를 담아 두고 기다리는 것은 뺀다. */
  private static Set<String> keeps(FrontDoc d) {
    // 화면 값의 이름 → 담는 곳
    Map<String, String> places = new LinkedHashMap<>();
    for (Def x : d.defs) if (x.kind == Kind.VARIABLE && "".equals(x.key) && state(d, x) && d.tok(x.nameTok - 1).is(",") && d.tok(x.nameTok - 2).name()) places.put(d.tok(x.nameTok - 2).text(), x.name);
    for (String n : FrontCheck.data(d)) places.put("this." + n, "this." + n);
    places.keySet().removeIf(n -> n.toLowerCase(Locale.ROOT).contains("promise"));
    for (int k = 0; k < d.toks.size() && !places.isEmpty(); k++) {
      if (!d.tok(k).name()) continue;
      boolean mine = d.tok(k - 1).is(".") && d.tok(k - 2).name("this");
      Tok before = d.tok(mine ? k - 3 : k - 1);
      // await job · job.then( · use(job)
      if (before.name("await") || before.is("(") && d.tok(k - 2).name("use") || d.tok(k + 1).is(".") && OF_PROMISE.contains(d.tok(k + 2).text())) places.remove((mine ? "this." : "") + d.tok(k).text());
    }
    return new LinkedHashSet<>(places.values());
  }

  /** from~to 의 값을 그대로 화면 값에 담는가: setRows(값) · this.rows = 값. */
  private static boolean kept(FrontDoc d, int from, int to, Set<String> keeps) {
    if (d.tok(from - 1).is("(")) return d.tok(to + 1).is(")") && d.tok(from - 2).name() && plain(d, from - 2) && keeps.contains(d.tok(from - 2).text());
    boolean ends = to + 1 >= d.toks.size() || d.tok(to + 1).is(";") || d.tok(to + 1).is("}") || d.newLineBefore(to + 1) && !d.tok(to + 1).is(".") && !d.tok(to + 1).is("?.");
    return ends && d.tok(from - 1).is("=") && d.tok(from - 2).name() && d.tok(from - 3).is(".")
           && (d.tok(from - 2).name("value") && d.tok(from - 4).name() || d.tok(from - 4).name("this") && plain(d, from - 4) && keeps.contains("this." + d.tok(from - 2).text()));
  }

  /** at 에서 만든 변수를 같은 블록에서 기다리지 않고 「변수.필드」 로 쓰거나 화면 값에 담는가. */
  private static boolean opened(FrontDoc d, int at, Set<String> keeps) {
    String name = d.tok(at).text();
    int end = d.outer[at] >= 0 && d.pair[d.outer[at]] > 0 ? d.pair[d.outer[at]] : d.toks.size();
    boolean uses = false;
    for (int k = at + 1; k < end; k++) {
      if (!d.tok(k).name(name) || !plain(d, k)) continue;
      if (d.tok(k - 1).name("await") || d.tok(k + 1).is("=")) return false;
      if ((d.tok(k + 1).is(".") || d.tok(k + 1).is("?.")) && !OF_PROMISE.contains(d.tok(k + 2).text()) || kept(d, k, k, keeps)) uses = true;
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
      boolean component = x.function && !x.params.isEmpty() && !d.tags.isEmpty() && !d.page && !x.name.isEmpty() && Character.isUpperCase(x.name.charAt(0));
      if (x.function && !x.params.isEmpty() && x.params.get(0).name().equals("props") && (x.name.equals("setup") || component)) takers.add(x);
      if (component) taken(d, x, out);
    }
    Set<String> given = FrontParts.props(d);
    for (int k = 0; k < d.toks.size(); k++) {
      Tok t = d.tok(k);
      if (!t.name() || !plain(d, k) || !d.tok(k + 1).is(".") || !d.tok(k + 2).name()) continue;
      boolean mine = t.name("this") && given != null && given.contains(d.tok(k + 2).text());
      int at = k;
      boolean taken = t.name("props") && takers.stream().anyMatch(x -> x.contains(at)) && d.defs.stream().noneMatch(x -> x.kind == Kind.VARIABLE && x.name.equals("props"));
      if (!mine && !taken && !holders.contains(t.text())) continue;
      String inside = inside(d, k, k + 3);
      if (sign(d, k + 3) || stepped(d, k)) out.add(t.text() + "." + d.tok(k + 2).text());
      else if (inside != null && owned(d, inside)) out.add(inside);
    }
    if (!d.ext.equals("vue") || given == null) return out;
    holders.add("$props");
    // 화면에서 props. 없이 써도 받은 것인 이름들.
    Set<String> open = new LinkedHashSet<>(given);
    open.removeAll(FrontCheck.made(d));
    open.removeAll(FrontParts.models(d));
    for (Def x : d.defs) if (x.kind == Kind.VARIABLE) open.remove(x.name);
    for (Tag t : d.tags) for (Attr a : t.attrs()) {
      String v = a.value().strip();
      if (a.name().startsWith("@") || a.name().startsWith("v-on:") || a.name().startsWith(":")) {
        if (given.stream().anyMatch(v::contains)) changed(d, a, given, open, holders, out);
        continue;
      }
      if (!a.name().startsWith("v-model")) continue;
      Matcher m = PLACE.matcher(v);
      if (!m.matches()) continue;
      boolean held = holders.contains(m.group(1)) && v.startsWith(".", m.end(1));
      String of = held ? v.substring(m.end(1) + 1) : v;
      // v-model="member.name" 도 받은 객체를 바꾼다. member.value 는 ref 다.
      if ((held ? given : open).contains(of.split("[.\\[]", 2)[0]) && !(of.contains(".") && OF_ELEMENT.contains(of.substring(of.lastIndexOf('.') + 1))) && !row(d, v)) out.add("v-model=\"" + v + "\"");
    }
    return out;
  }

  /** @close="visible = false" 처럼 화면의 식에서 받은 값을 바꾸는 곳. */
  private static void changed(FrontDoc d, Attr a, Set<String> given, Set<String> open, Set<String> holders, Set<String> out) {
    FrontDoc in = d.snippet(a);
    Set<String> bound = bound(in, 0, in.toks.size());
    for (int k = 0; k < in.toks.size(); k++) {
      String n = in.tok(k).name() && plain(in, k) ? in.tok(k).text() : "";
      if (bound.contains(n)) continue;
      boolean held = holders.contains(n) && in.tok(k + 1).is(".") && given.contains(in.tok(k + 2).text());
      if (!held && !open.contains(n)) continue;
      int at = held ? k + 3 : k + 1;
      String inside = inside(in, k, at);
      boolean stepped = stepped(in, k);
      // 그 문장만 적는다. 옆의 문장을 고친 것은 새로 바꾼 것이 아니다.
      if (stepped || (held ? sign(in, at) : sets(in, k))) out.add(a.name() + "=\"" + in.text.substring(in.tok(stepped ? k - 1 : k).from(), in.tok((stepped ? at : Math.max(in.exprEnd(at + 1, in.toks.size()), at + 1)) - 1).to()).replaceAll("\\s+", " ") + "\"");
      else if (inside != null && owned(d, inside)) out.add(inside);
    }
  }

  /** 이름 하나나 이름.이름 · 이름[…] */
  private static final Pattern PLACE = Pattern.compile("([\\w$]++)(?:\\.[\\w$]++|\\[[^\\[\\]]*+])*+");

  /** {@link #props} 의 한 줄이 받은 값의 안쪽을 바꾸는 것인가. */
  static boolean inside(String line) { return INSIDE.matcher(line).matches(); }

  private static final Pattern INSIDE = Pattern.compile("(?s)v-model=\"(?:\\$?props\\.)?+[\\w$]+[.\\[].*|.* =|.*\\(\\)");

  /** 컴포넌트가 ({ rows }) 로 받은 것의 안쪽을 바꾸는 곳. 안에서 다시 만들거나 다시 넣은 이름은 뺀다. */
  private static void taken(FrontDoc d, Def x, Set<String> out) {
    Set<String> names = new LinkedHashSet<>(x.params.get(0).keys().keySet());
    if (names.isEmpty()) return;
    names.removeAll(bound(d, x.body, x.to));
    for (Def y : d.defs) if (y != x && y.kind != Kind.PROPERTY && y.kind != Kind.METHOD && x.contains(y.nameTok) && !d.tok(y.nameTok - 1).is(".")) names.remove(y.name);
    // ...rest 는 새로 만든 객체다.
    for (int k = x.from; k < x.body; k++) if (d.tok(k).is("...")) names.remove(d.tok(k + 1).text());
    for (int k = x.body; k < x.to; k++) {
      if (!d.tok(k).name() || !names.contains(d.tok(k).text()) || !plain(d, k) || d.attributes.contains(d.tok(k).from())) continue;
      String inside = inside(d, k, k + 1);
      if (inside != null && owned(d, inside)) out.add(inside);
    }
  }

  /** ag-grid 셀 렌더러 파일인가. */
  private static final Pattern RENDERER = Pattern.compile("CellRenderer|\\b(?:refreshCells|setDataValue|colDef)\\b");
  private static final Pattern PARAMS_ROW = Pattern.compile("(?:[\\w$]+\\.)?params\\.(?:data|node)[.\\[]");
  private static final Pattern ROW = Pattern.compile("(?:[\\w$]+\\.)?(?:data|node)[.\\[]");

  /** ag-grid 가 셀 렌더러에 넘긴 행인가. 그리드의 것이라 바꿔도 된다. */
  private static boolean row(FrontDoc d, String place) { return PARAMS_ROW.matcher(place).lookingAt() || ROW.matcher(place).lookingAt() && RENDERER.matcher(d.text).find(); }

  /** 정말 넘겨받은 값을 바꾸는 것인가: 화면 요소 · ref · 라우터 · 그리드의 행이 아니고, push() 는 배열로 쓰는 것이 보일 때만. */
  private static boolean owned(FrontDoc d, String inside) {
    if (row(d, inside)) return false;
    String[] all = inside.replaceAll("\\[[^\\[\\]]*+]", "").split("[^\\w$]+");
    for (String n : all) if (OF_ELEMENT.contains(n)) return false;
    if (inside.endsWith(" =")) return true;
    String last = all[all.length - 2];
    if (NOT_ARRAY.contains(last)) return false;
    String n = "(?<![\\w$])" + Pattern.quote(last);
    return Pattern.compile(n + "\\s*\\??\\.\\s*(?:map|filter|forEach|some|every|find|reduce|slice|concat)\\s*\\(|" + n + "\\??\\s*:\\s*(?:\\{\\s*type\\s*:\\s*)?(?:\\(?\\s*(?:\\(\\)\\s*=>\\s*)?\\[|(?:Readonly)?Array\\b|[\\w$.]+(?:<[\\w$, ]*>)?\\[])|\\s(?:in|of)\\s+(?:[\\w$]+\\.)*" + n + "(?![\\w$])").matcher(d.text).find();
  }

  /** k 의 이름부터 at 뒤로 이어진 [0] · .items 의 안쪽을 바꾸면 그 글(rows[0].st = · rows.items.push()), 아니면 null. */
  private static @Nullable String inside(FrontDoc d, int k, int at) {
    int from = at;
    while (true) {
      if (d.tok(at).is("[") && d.pair[at] > 0) at = d.pair[at] + 1;
      else if (d.tok(at).is(".") && d.tok(at + 1).name() && !d.tok(at + 2).is("(")) at += 2;
      else break;
    }
    String of = d.text.substring(d.tok(k).from(), d.tok(at - 1).to());
    if (d.tok(at).is(".") && MUTATES.contains(d.tok(at + 1).text()) && d.tok(at + 2).is("(")) return of + "." + d.tok(at + 1).text() + "()";
    return at > from && sign(d, at) ? of + " =" : null;
  }

  /** useState · useReducer 로 만든 것인가. */
  private static boolean state(FrontDoc d, Def x) { return STATES.contains(d.tok(x.from).text()) || d.tok(x.from + 1).is(".") && STATES.contains(d.tok(x.from + 2).text()); }

  /** setter 를 받지 않았거나 new Audio() 처럼 객체를 만들어 둔 state 인가. 그리는 값이 아니라 메서드로 쓰는 것이다. */
  private static boolean instance(FrontDoc d, Def x) {
    if (d.tok(x.nameTok + 1).is("]")) return true;
    int at = x.from;
    while (at < x.to && !d.tok(at).is("(")) at++;
    if (d.tok(at + 1).is("(") && d.tok(at + 2).is(")") && d.tok(at + 3).is("=>")) at += 3;
    return d.tok(at + 1).name("new") && !d.tok(at + 2).name("Array");
  }

  private static Set<String> states(FrontDoc d, Set<String> bound) {
    Set<String> names = new LinkedHashSet<>();
    for (Def x : d.defs) if (x.kind == Kind.VARIABLE && "".equals(x.key) && state(d, x) && d.tok(x.nameTok - 1).is("[") && !instance(d, x) && alone(d, bound, x.name)) names.add(x.name);
    Set<String> out = new LinkedHashSet<>();
    for (int k = 0; k < d.toks.size() && !names.isEmpty(); k++) {
      String n = d.tok(k).name() ? d.tok(k).text() : "";
      if (!names.contains(n) || !plain(d, k) || d.tok(k - 1).is("...")) continue;
      String inside = inside(d, k, k + 1);
      if (sets(d, k)) out.add(n + " =");
      else if (inside != null) out.add(inside);
    }
    return out;
  }

  // ---------------------------------------------------------------- key

  private static final Pattern KEYED = Pattern.compile("(?::|v-bind:)?key|v-bind");

  private static Set<String> keys(FrontDoc d) {
    Set<String> out = new LinkedHashSet<>();
    if (d.ext.equals("vue")) {
      for (Tag t : d.tags) {
        // <template v-for> 의 key 는 안쪽에 있을 수 있고, <slot> 에는 key 를 쓸 수 없다.
        String each = t.attr("v-for");
        if (each != null && !t.name().equals("template") && !t.name().equals("slot") && t.attrs().stream().noneMatch(a -> KEYED.matcher(a.name()).matches())) out.add("<" + t.name() + " v-for=\"" + each.strip().replaceAll("\\s+", " ") + "\">");
      }
      return out;
    }
    if (d.page || d.tags.isEmpty()) return out;
    for (int k = 1; k < d.toks.size(); k++) {
      if (!d.tok(k).name("map") || !d.tok(k - 1).is(".") || !d.tok(k + 1).is("(") || d.pair[k + 1] < 0 || d.tok(k - 2).name("Children")) continue;
      // Children.toArray() 는 key 를 넣어 준다.
      if (d.tok(d.outer[k] - 1).name("toArray")) continue;
      int arrow = d.arrow(k + 2, d.pair[k + 1]);
      if (arrow < 0) continue;
      int at = first(d, arrow + 1, d.pair[k + 1]);
      if (at < 0) continue;
      String of = d.tok(k - 2).name() ? d.tok(k - 2).text() + ".map" : "map";
      if (d.tok(at + 1).is(">")) out.add(of + " <>");
      Tag t = null;
      for (Tag x : d.deep) if (x.from() == d.tok(at).from()) t = x;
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
