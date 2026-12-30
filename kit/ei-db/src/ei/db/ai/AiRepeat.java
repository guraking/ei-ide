package ei.db.ai;

/** 받는 글(생각 글 포함)이 같은 토막을 되풀이하는지 본다. 끝내지 못하고 같은 말을 쏟아내는 모델을 한도까지 기다리지 않고 멈춘다. */
final class AiRepeat {
  /** 되풀이로 보는 토막의 길이(글자)와 이어진 횟수. 짧은 구분선이나 같은 줄 두세 번은 되풀이가 아니다. */
  static final int SHORTEST = 60;
  static final int LONGEST = 1_200;
  static final int TIMES = 6;
  /** 이만큼 새로 받을 때마다 본다. */
  private static final int EVERY = 1_500;
  private static final int TAIL = LONGEST * TIMES;

  private final StringBuilder tail = new StringBuilder();
  private int fresh;

  /** 조각을 더한다. 지금 끝이 되풀이면 true. */
  boolean add(String piece) {
    tail.append(piece);
    fresh += piece.length();
    if (fresh < EVERY) return false;
    fresh = 0;
    if (tail.length() > TAIL * 2) tail.delete(0, tail.length() - TAIL);
    return looping(tail);
  }

  /** 글의 끝이 같은 토막(SHORTEST~LONGEST 글자)을 TIMES 번 이은 것인가. */
  static boolean looping(CharSequence s) {
    int n = s.length();
    for (int p = SHORTEST; p <= LONGEST && p * TIMES <= n; p++) {
      boolean same = true;
      for (int i = n - p * TIMES; i < n - p && same; i++) same = s.charAt(i) == s.charAt(i + p);
      if (same) return true;
    }
    return false;
  }
}
