package ei.db.front;

import java.util.Set;

/**
 * 고칠 수 있는 곳 하나: 화면 · 화면 함수 · 컨트롤러 · 서비스 · 매퍼 · 쿼리 · DTO. IntelliJ 클래스를 쓰지 않는다.
 *
 * @param name   화면에 보일 이름(OrderService.save · OrderMapper.xml · insertOrder)
 * @param about  한 줄 설명(주석 · Swagger 설명). 없으면 빈 글
 * @param side   필드를 받는 쪽인지 돌려주는 쪽인지
 * @param fields 이곳에 있는 필드 · 칼럼 이름들({@link FixRank#key} 로 바꾼 것). 필드를 다 알 수 없는 곳(Map · SELECT * · 자바 코드)이면 null
 * @param source 소스
 * @param depth  화면이 부르는 컨트롤러에서 몇 번 더 들어간 곳인지
 */
public record FixSpot(Kind kind, String name, String about, Side side, Set<String> fields, String source, int depth) {
  public enum Kind { SCREEN, SCRIPT, CONTROLLER, SERVICE, METHOD, MAPPER, SELECT, INSERT, UPDATE, DELETE, REPOSITORY, DTO, REMOTE }

  /** REQUEST 는 저장하려고 보낸 값, CONDITION 은 조회 조건으로 보낸 값, RESPONSE 는 화면에 보일 값, READ 는 조회 조건이면서 화면에 보일 값(파라미터와 결과가 같은 VO), NONE 은 견주지 않음. */
  public enum Side {
    REQUEST, CONDITION, RESPONSE, READ, BOTH, NONE;

    private boolean reads() { return this == CONDITION || this == RESPONSE || this == READ; }

    /** 같은 곳을 두 쪽에서 쓸 때의 쪽. 조회 조건으로만 견주는 것이 가장 약하다. */
    public Side with(Side o) {
      if (this == o || o == NONE) return this;
      if (this == NONE) return o;
      if (reads() && o.reads()) return READ;
      if (o == CONDITION) return this;
      return this == CONDITION ? o : BOTH;
    }
  }

  public FixSpot on(Side now) { return now == side ? this : new FixSpot(kind, name, about, now, fields, source, depth); }
}
