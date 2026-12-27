package ei.db.ai;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** AI 가 후보 몇 개로 시작해, 검색하고 읽으며 원인을 찾은 뒤에 답하게 하는 글. */
public final class AiDig {
  private AiDig() {}

  /** 처음에 붙이는 소스와, 한 번에 더 보내는 소스의 길이(글자). 나머지 자리는 AI 가 찾아 읽는다. */
  public static final int FIRST = 60_000;
  public static final int READ = 45_000;
  /** 검색 · 읽기를 되풀이하는 수. */
  public static final int ROUNDS = 24;
  /** 새로 보낸 것이 없는 검색 · 읽기가 이만큼 이어지면 그만 찾게 한다. */
  public static final int IDLE = 3;
  /** 고른 것 말고 이름만 알리는 후보 수. */
  private static final int OTHERS = 25;

  /** 질문 뒤에 붙이는, 원인을 찾는 법. */
  public static final String FIND = """

      [지금 할 일] 아직 답이나 코드를 쓰지 않는다. 먼저 소스를 찾아 읽으며 원인을 확인한다.
      위의 소스는 이름과 설명만 보고 고른 후보라 상관없는 것도 있고, 진짜 원인이 있는 파일이 빠졌을 수도 있다.
      한 번에 한 걸음씩 한다. 읽은 것에서 알게 된 사실을 「메모: 파일 이름과 줄이나 메서드, 사실」 로 한 줄씩 적고, 이어서 볼 것을 아래처럼 달라고 한다.
      필요: 클래스이름.메서드이름 (또는 쿼리 id · 파일 · 테이블 이름, 여러 개면 쉼표로)
      필요: 파일이름.확장자 120~260 (긴 파일에서 볼 줄 범위)
      검색: 찾을 글자 (소스에 적힌 그대로. 칼럼 · 함수 · 이벤트 이름 · 화면 글자. 그 글자가 있는 파일과 줄을 모두 알려 준다)
      찾는 법:
      - 사용자가 하는 일을 차례대로 따라간다: 화면의 버튼 · 이벤트 함수 → 그 안에서 부르는 함수와 API → 컨트롤러 → 서비스 → 쿼리 → 저장한 값을 다시 읽는 화면과 쿼리. 부르는 함수는 이름으로 짐작하지 않고 읽는다.
      - 함수 안에서는 실제로 실행되는 차례를 본다. 비동기 호출이 끝나기 전 · 실패했을 때 · 빈 값이 왔을 때 무엇이 이미 바뀌었고 무엇이 안 바뀌는가.
      - 값이 이상하면 그 칼럼 · 변수를 검색해 저장하는 곳과 읽는 곳을 모두 본다. 저장하는 모양과 찾는 조건이 맞는가, 상태가 바뀌어도 그대로 남는 값은 없는가.
      - 에러 번호가 있으면 그 에러를 낼 수 있는 식을 찾아, 어떤 데이터일 때 나는지 말할 수 있어야 한다.
      원인을 읽은 줄로 설명할 수 있을 때만 「필요:」 · 「검색:」 없이 아래처럼 쓴다. 코드는 쓰지 않는다.
      원인: 파일의 어느 줄이 왜 그 증상을 만드는지
      고칠 곳: 파일의 메서드 · 쿼리 id 마다 무엇을 어떻게
      """;

  /** 처음 말한 원인을 되짚게 하는 글. */
  public static final String CHECK = """
      [다시 확인] 위의 원인이 틀렸다고 치고 소스로 따져 본다.
      1. 사용자가 하는 일부터 증상까지, 읽은 줄만으로 끊기지 않고 이어지는가. 읽지 않고 짐작한 곳이 있으면 읽는다.
      2. 그 일을 하는 코드가 없다고 했으면 정말 없는지 검색한다. 이미 있으면 그것이 왜 안 되는지가 원인이다.
      3. 「가끔」 · 「있는 것도」 · 「다시 추가하면」 처럼 요청에 적힌 조건일 때만 생기는 까닭까지 설명되는가.
      4. 같은 잘못이 있는 다른 곳(같은 칼럼 · 같은 조건 · 같은 이름의 함수, 등록 · 상세처럼 짝인 화면)을 검색한다.
      5. 고칠 방법대로 했을 때 증상이 정말 없어지는가. 저장된 값의 모양(구분자 · 빈칸 · null)까지 맞는가.
      6. 고칠 곳이 맞는가. 저장된 값이 틀려서 생긴 증상이면 그 값을 저장 · 갱신하는 코드(서비스 · INSERT · UPDATE)를 고친다. 읽는 조회마다 조건을 붙이면 틀린 값은 그대로 남고 빠뜨린 조회에서 또 나온다. 값은 맞는데 조회 하나가 잘못 읽을 때만 그 조회를 고친다.
      7. 여러 곳이 같이 쓰는 데이터면, 바꿔도 되는 때(다른 곳에서 더 쓰지 않을 때)를 조건으로 넣었는가.
      8. 고칠 곳마다 정말 고쳐야 하는가. 이미 있는 조건으로 걸러지는 곳은 뺀다.
      더 봐야 하면 「필요:」 · 「검색:」 으로 달라고 한다. 다 확인했으면 바로잡은 「원인:」 과 「고칠 곳:」 을 처음부터 다시 쓴다.
      """;

  /** 이미 결과를 준 검색만 되풀이했을 때 보내는 글. */
  public static final String AGAIN = "이미 찾아 준 검색이다. 위의 [검색: …] 결과에서 볼 곳을 골라 「필요: 파일이름.확장자 120~260」 으로 읽는다. 더 볼 것이 없으면 「원인:」 과 「고칠 곳:」 을 쓴다.\n";

  private static final Pattern NOTE = Pattern.compile("(?m)^[\\s>*#-]*(메모|원인)[*\\s]*[::][*\\s]*(\\S.*)$");

  /** 찾는 동안 적은 「메모:」 · 「원인:」 을 화면에 보일 줄들로. */
  public static List<String> notes(String said) {
    List<String> out = new ArrayList<>();
    for (Matcher m = NOTE.matcher(said.replaceAll("(?s)<think>.*?</think>", "")); m.find(); ) out.add((m.group(1).equals("원인") ? "원인: " : "· ") + m.group(2).replaceAll("\\*\\*|`", "").strip());
    return out;
  }

  /** 원인을 확인한 뒤 답을 쓰게 하는 글. change 면 코드로 고친다. */
  public static String write(String question, boolean change) {
    return "이제 확인한 원인으로 [질문] 에 답한다.\n[질문]\n" + question + "\n" +
           (change ? "확인한 「고칠 곳」 만 코드로 고친다. 원인을 두세 문장으로 먼저 쓰고, 고칠 곳을 하나도 빠뜨리지 않는다. 고치는 파일의 그 자리를 읽지 않았으면 먼저 달라고 한다.\n" : "");
  }

  /** 고르지 않은 후보들. 처음 고른 것이 틀렸을 때 볼 것이다. */
  public static String others(AiSource source, AiPick.Result pick) {
    Set<Path> has = new HashSet<>();
    for (AiPick.File f : pick.files()) has.add(f.path());
    List<AiPick.File> left = AiPick.files(source, pick.found(), has, OTHERS);
    if (left.isEmpty()) return "";
    StringBuilder b = new StringBuilder("\n[보내지 않은 다른 후보]\n");
    for (AiPick.File f : left) AiPick.line(b.append("- "), f);
    return b.toString();
  }

  /** 찾는 동안 읽은 파일 가운데 답에 이름이 나온 것(없으면 읽은 것 모두)과 picked 가운데 답에 나온 것. 이어지는 질문에 쓴다. */
  public static List<AiPick.File> kept(List<AiPick.File> picked, List<AiPick.File> read, String said) {
    Map<Path, AiPick.File> named = new LinkedHashMap<>();
    Map<Path, AiPick.File> all = new LinkedHashMap<>();
    List<AiPick.File> both = new ArrayList<>(picked);
    both.addAll(read);
    for (AiPick.File f : both) {
      all.putIfAbsent(f.path(), f);
      String name = f.path().getFileName().toString();
      if (said.contains(name) || said.matches("(?s).*(?<![\\w$])" + Pattern.quote(name.replaceFirst("\\..*", "")) + "(?![\\w$]).*")) named.putIfAbsent(f.path(), f);
    }
    return List.copyOf((named.isEmpty() ? all : named).values());
  }
}
