package ei.db.front;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 「만들 내용」 글에 적힌 테이블 · 칼럼 이름을 DB 의 이름과 견준다. IntelliJ 클래스를 쓰지 않는다. */
public final class SpecNames {
  private SpecNames() {}

  /** DB 이름처럼 적은 낱말: 밑줄이 있거나(tb_dlv_plan) 모두 대문자(ORDERS). DATE · CHAR 같은 낱말은 견줄 때 걸러진다. */
  private static final Pattern NAME = Pattern.compile("(?<![A-Za-z0-9_$#])(?:[A-Z][A-Z0-9$#]+|[A-Za-z][A-Za-z0-9$#]*_[A-Za-z0-9_$#]*)(?![A-Za-z0-9_$#])");

  /** 글에 적힌 차례의 테이블들. known 에 있는 이름 그대로(대소문자는 가리지 않는다) 돌려준다. */
  public static List<String> tables(String text, Collection<String> known) {
    Map<String, String> byUpper = new HashMap<>();
    for (String k : known) byUpper.put(k.toUpperCase(Locale.ROOT), k);
    Set<String> out = new LinkedHashSet<>();
    Matcher m = NAME.matcher(text);
    while (m.find()) {
      String k = byUpper.get(m.group().toUpperCase(Locale.ROOT));
      if (k != null) out.add(k);
    }
    return new ArrayList<>(out);
  }

  /** 이름 · 주석이 딱 맞는 테이블이 없을 때 비슷한 것으로 고르는 수. */
  private static final int SIMILAR = 3;
  /** 테이블 이름 앞뒤에 붙는, 질문에는 안 쓰는 말. */
  private static final Pattern PREFIX = Pattern.compile("^(?:TBL?|T|TM|TD|TH)_(?=.{3})");
  private static final Pattern TAIL = Pattern.compile("(?:테이블|정보|마스터|마스타|기본|관리|목록|헤더|원장)$");
  /** 낱말 끝에 붙는 토씨. */
  private static final Pattern PARTICLE = Pattern.compile("(?:에서는|에서|에게|으로|까지|부터|별로|마다|처럼|이랑|하고|만|별|의|을|를|이|가|은|는|에|로|와|과|도|들|랑)$");
  private static final Pattern NOT_WORD = Pattern.compile("[^\\p{L}\\p{N}]+");
  private static final Pattern CORE_END = Pattern.compile("[(\\[:/,.]");
  /** 어느 질문에나 나와서 테이블을 가리키지 않는 말. */
  private static final Set<String> COMMON = Set.of("쿼리", "테이블", "칼럼", "컬럼", "조회", "목록", "데이터", "화면", "코드", "정보", "상태", "건수", "집계", "통계", "매퍼", "조건",
    "검색", "등록", "수정", "삭제", "저장", "추가", "파일", "소스", "설명", "이름", "번호", "날짜", "결과", "전체", "최근", "사용", "관리", "만들어", "만들", "작성", "해줘", "보여줘", "알려줘", "뽑아줘",
    "이거", "이것", "그거", "우리", "해주", "조인", "인덱스", "오류", "에러", "기준", "내역", "이력", "순서", "메뉴", "로그", "공통");

  /**
   * 글이 말로 가리키는 테이블들(「거래처 테이블」 → 주석이 「거래처 마스터」 인 테이블, 「vendor」 → TB_VENDOR). comments 는 테이블 → 주석(없으면 null).
   * 이름 · 주석이 통째로 나온 것이 먼저(긴 것부터)이고, 낱말만 겹치는 것은 SIMILAR 개까지.
   */
  public static List<String> mentioned(String text, Map<String, String> comments) {
    List<String> words = new ArrayList<>();
    for (String w : NOT_WORD.split(text)) {
      String word = PARTICLE.matcher(w).replaceFirst("");
      if (word.length() < 2) word = w;
      if (word.length() >= 2 && !COMMON.contains(w) && !COMMON.contains(word)) words.add(word.toLowerCase(Locale.ROOT));
    }
    String joined = NOT_WORD.matcher(text).replaceAll("").toLowerCase(Locale.ROOT);
    Map<String, Integer> exact = new HashMap<>();
    Map<String, Integer> similar = new HashMap<>();
    for (Map.Entry<String, String> t : comments.entrySet()) {
      String name = PREFIX.matcher(t.getKey().toUpperCase(Locale.ROOT)).replaceFirst("").replace("_", "").toLowerCase(Locale.ROOT);
      String comment = t.getValue() == null ? "" : CORE_END.split(t.getValue().strip(), 2)[0].toLowerCase(Locale.ROOT);
      String core = NOT_WORD.matcher(comment).replaceAll("");
      String bare = TAIL.matcher(core).replaceFirst("");
      if (bare.length() >= 2) core = bare;
      if (words.contains(name)) exact.put(t.getKey(), name.length());
      else if (core.length() >= 2 && !COMMON.contains(core) && joined.contains(core)) exact.put(t.getKey(), core.length());
      else {
        int hit = 0;
        for (String c : NOT_WORD.split(comment)) for (String w : words) if (c.length() >= 2 && c.startsWith(w)) hit++;
        if (hit > 0) similar.put(t.getKey(), hit);
      }
    }
    List<String> out = new ArrayList<>(exact.keySet());
    out.sort(Comparator.comparing((String t) -> -exact.get(t)).thenComparing(t -> t));
    List<String> near = new ArrayList<>(similar.keySet());
    // 딱 맞는 것이 있으면 두 낱말이 겹치는 것만 더한다.
    if (!out.isEmpty()) near.removeIf(t -> similar.get(t) < 2);
    near.sort(Comparator.comparing((String t) -> -similar.get(t)).thenComparing(t -> comments.get(t).length()).thenComparing(t -> t));
    out.addAll(near.subList(0, Math.min(SIMILAR, near.size())));
    return out;
  }

  /** 밑줄이 있는 대문자 이름 가운데 테이블(tables)에도 그 칼럼(columns)에도 없는 것. 잘못 읽었거나 잘못 적은 이름일 수 있다. */
  public static List<String> unknown(String text, Collection<String> tables, Collection<String> columns) {
    Set<String> known = new LinkedHashSet<>();
    for (String t : tables) known.add(t.toUpperCase(Locale.ROOT));
    for (String c : columns) known.add(c.toUpperCase(Locale.ROOT));
    Set<String> out = new LinkedHashSet<>();
    Matcher m = NAME.matcher(text);
    while (m.find()) {
      String n = m.group();
      if (n.indexOf('_') > 0 && n.equals(n.toUpperCase(Locale.ROOT)) && !known.contains(n)) out.add(n);
    }
    return new ArrayList<>(out);
  }
}
