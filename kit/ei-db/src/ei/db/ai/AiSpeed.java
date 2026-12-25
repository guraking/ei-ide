package ei.db.ai;

/** 엔진이 답 끝마다 주는 수치(timings)를 모아, 초당 몇 토큰을 썼는지와 보조 모델이 미리 쓴 토큰을 큰 모델이 얼마나 받았는지 낸다. IntelliJ 클래스를 쓰지 않는다. */
public final class AiSpeed {
  private double tokens;
  private double millis;
  private double drafted;
  private double accepted;

  public synchronized void add(Object timings) {
    double ms = number(timings, "predicted_ms");
    if (ms <= 0) return;
    tokens += number(timings, "predicted_n");
    millis += ms;
    drafted += number(timings, "draft_n");
    accepted += number(timings, "draft_n_accepted");
  }

  /** 초당 토큰 수. 모르면 0. */
  public synchronized long perSecond() { return millis > 0 ? Math.round(tokens * 1000 / millis) : 0; }

  /** 보조 모델의 적중률(%). 보조 모델 없이 썼으면 -1. */
  public synchronized int hit() { return drafted > 0 ? (int)Math.round(accepted * 100 / drafted) : -1; }

  private static double number(Object timings, String key) { return Json.at(timings, key) instanceof Number n ? n.doubleValue() : 0; }
}
