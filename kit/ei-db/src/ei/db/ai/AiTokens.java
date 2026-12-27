package ei.db.ai;

import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * 모델이 한 번에 읽는 글 가운데 쓴 양(토큰). limit 는 모델의 끝(모르면 0). rules · past · sent 는 규칙 파일 · 앞 대화 · 이번 질문과 소스가 쓴 어림값이고 answer 는 생각과 답이다.
 * IntelliJ 클래스를 쓰지 않는다.
 */
public record AiTokens(int limit, int rules, int past, int sent, int answer) {
  public static final AiTokens NONE = new AiTokens(0, 0, 0, 0, 0);
  /** 이만큼 차면(%) 색으로 알린다. */
  private static final int WARM = 75;
  private static final int HOT = 90;

  public enum Level { NORMAL, WARM, HOT }

  /** 엔진이 준 수치(timings)로. 앞의 것(규칙 · 앞 대화 past 개 · 나머지)은 글자 수대로 나눈다. 수치가 없으면 null. */
  public static @Nullable AiTokens of(Object timings, int limit, List<AiChat.Message> messages, int past) {
    int prompt = number(timings, "prompt_n") + number(timings, "cache_n");
    if (prompt <= 0) return null;
    long[] chars = new long[3];
    for (int k = 0; k < messages.size(); k++) chars[k == 0 ? 0 : k <= past ? 1 : 2] += messages.get(k).content().length();
    long all = Math.max(1, chars[0] + chars[1] + chars[2]);
    int rules = (int)(prompt * chars[0] / all);
    int before = (int)(prompt * chars[1] / all);
    return new AiTokens(limit, rules, before, prompt - rules - before, number(timings, "predicted_n"));
  }

  public int used() { return rules + past + sent + answer; }

  /** 찬 정도(%). 끝을 모르면 0. */
  public int percent() { return limit <= 0 ? 0 : (int)Math.min(100, Math.round(used() * 100.0 / limit)); }

  public Level level() { return percent() >= HOT ? Level.HOT : percent() >= WARM ? Level.WARM : Level.NORMAL; }

  private static int number(Object timings, String key) { return Json.at(timings, key) instanceof Number n ? n.intValue() : 0; }
}
