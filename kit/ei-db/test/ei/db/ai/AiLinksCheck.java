package ei.db.ai;

import ei.db.front.Hunks;
import ei.db.front.NameGuess;

import java.util.List;

/** 답의 이름을 소스 자리로 잇기 · 모른다고 한 이름 · 바뀐 곳 · 컨트롤러 이름 짐작 점검. main 으로 돌린다. */
public final class AiLinksCheck {
  private static int count;

  private static void eq(Object actual, Object expected) {
    count++;
    if (!String.valueOf(expected).equals(String.valueOf(actual))) throw new AssertionError(count + "번째\n기대: " + expected + "\n실제: " + actual);
  }

  private static final String SERVICE = """
    package a;

    public class OrderService {
      private final OrderMapper orderMapper;

      public OrderDto find(Long id) {
        return orderMapper.selectOrder(id);
      }

      public void save(OrderDto in) {
        check(in);
        orderMapper.insertOrder(in);
      }
    }
    """;
  private static final String MAPPER = """
    <?xml version="1.0"?>
    <mapper namespace="a.OrderMapper">
      <select id="selectOrder">SELECT ORDER_NO FROM TB_ORDER WHERE ID = #{id}</select>
    </mapper>
    """;
  private static final String FACE = "package a;\n\npublic interface OrderMapper {\n  OrderDto selectOrder(Long id);\n}\n";
  private static final String VUE = "<template><div/></template>\n<script setup>\nconst rows = ref([])\nfunction search() {\n  load()\n}\nconst load = async () => {\n}\n</script>\n";
  private static final List<AiLinks.Source> ALL = List.of(new AiLinks.Source("w/OrderService.java", SERVICE), new AiLinks.Source("w/OrderMapper.xml", MAPPER),
                                                          new AiLinks.Source("w/OrderMapper.java", FACE), new AiLinks.Source("w/order/OrderList.vue", VUE));

  /** 이름이 가리키는 파일과 줄. */
  private static String at(String name) {
    AiLinks.Spot s = AiLinks.find(name, ALL);
    if (s == null) return "없음";
    for (AiLinks.Source x : ALL) if (x.path().equals(s.path())) return x.file() + ":" + AiLinks.line(x.text(), s.offset());
    return "?";
  }

  public static void main(String[] args) {
    eq(at("OrderService"), "OrderService.java:3");
    eq(at("OrderService.java"), "OrderService.java:1");
    eq(at("OrderService.java:11"), "OrderService.java:11");
    eq(at("order/OrderList.vue"), "OrderList.vue:1");
    eq(at("OrderService.save()"), "OrderService.java:10");
    eq(at("OrderService#find(Long id)"), "OrderService.java:6");
    eq(at("OrderService.nothing()"), "없음");
    eq(at("orderMapper.selectOrder"), "OrderMapper.xml:3");
    eq(at("search()"), "OrderList.vue:4");
    eq(at("load"), "OrderList.vue:7");
    eq(at("rows"), "OrderList.vue:3");
    eq(at("TB_ORDER"), "OrderMapper.xml:3");
    eq(at("TB_NOPE"), "없음");
    eq(at("orderMapper.insertOrder(in);"), "OrderService.java:12");
    eq(at("null"), "없음");
    eq(at("x"), "없음");
    eq(at(""), "없음");

    eq(AiLinks.link("<b>L10~12</b> <code>save()</code> 와 OrderService.java", n -> "#" + n),
       "<b><a href=\"#L10\">L10</a>~<a href=\"#L12\">12</a></b> <a href=\"#save()\"><code>save()</code></a> 와 <a href=\"#OrderService.java\">OrderService.java</a>");
    eq(AiLinks.link("<b>L25, 40</b>", n -> null), "<b>L25, 40</b>");
    eq(AiLinks.link("<a href=\"x\">OrderService</a> HTML5 XL10 &lt;Li", n -> "#"), "<a href=\"x\">OrderService</a> HTML5 XL10 &lt;Li");
    eq(AiLinks.link("<code>List&lt;A&gt;</code>", n -> "[" + n + "]"), "<a href=\"[List<A>]\"><code>List&lt;A&gt;</code></a>");
    eq(AiLinks.names("L3 <code>save</code> OrderService.save()"), "[L3, save, OrderService.save()]");
    eq(AiLinks.offset("a\n  b\nc", 2), 4);
    eq(AiLinks.offset("a\nb", 99), 2);
    eq(AiLinks.line("a\nb", 2), 2);
    eq(AiLinks.method(SERVICE, SERVICE.indexOf("check(in)")), "save");
    eq(AiLinks.method(MAPPER, MAPPER.indexOf("ORDER_NO")), "selectOrder");
    eq(AiLinks.method(SERVICE, 0), "");

    eq(AiGaps.doubted("`PriceUtil.round()` 는 소스를 받지 못해 확인할 수 없습니다."), "[PriceUtil.round]");
    eq(AiGaps.doubted("받지 못한 파일:\n- OrderMapper.xml\n- `StockService`\n\n정상인 `OrderDto` 입니다."), "[OrderMapper.xml, StockService]");
    eq(AiGaps.doubted("`OrderService.save()` 는 null 이면 에러가 난다."), "[]");
    eq(AiGaps.doubted("```java\n// 알 수 없다 OrderDto\n```\n끝"), "[]");
    eq(AiGaps.doubted("").isEmpty(), true);
    eq(AiGaps.doubted("다른 객체면 매칭되지 않는다. `OrderItem` 의 필드 타입 확인이 필요하다."), "[OrderItem]");
    eq(AiGaps.doubted("`OrderService.save()` 는 null 확인이 필요하다."), "[]");
    eq(AiGaps.doubted("`OrderService.save()` 는 입력값 검증이 필요하다."), "[]");

    String after = SERVICE.replace("    check(in);\n", "    if (in == null) return;\n    check(in);\n");
    List<Hunks.Hunk> h = Hunks.of(SERVICE, after, List.of(new Hunks.Change(10, 10, 10, 11)));
    eq(h.size(), 1);
    eq(h.get(0).method(), "save");
    eq(h.get(0).line(), 11);
    eq(h.get(0).before().from() == h.get(0).before().to(), true);
    eq(h.get(0).after().text().split("\n")[h.get(0).after().from()].strip(), "if (in == null) return;");
    // 가까운 둘은 하나로, 먼 것은 따로. 빈 줄만 바뀐 것은 뺀다.
    String ten = "a\nb\nc\nd\ne\nf\ng\nh\ni\nj\nk\nl\n";
    eq(Hunks.of(ten, ten, List.of(new Hunks.Change(0, 1, 0, 1), new Hunks.Change(3, 4, 3, 4), new Hunks.Change(11, 12, 11, 12))).size(), 2);
    eq(Hunks.of("a\n\nb", "a\nb", List.of(new Hunks.Change(1, 2, 1, 1))), "[]");
    // 새 파일.
    eq(Hunks.of("", "x\ny", List.of(new Hunks.Change(0, 1, 0, 2))).get(0).after().text(), "x\ny");

    eq(NameGuess.controllers(List.of("getOrderItemListApi")).subList(0, 2), "[OrderItemListController, OrderItemListRestController]");
    eq(NameGuess.controllers(List.of("getOrderItemListApi")).contains("OrderItemController"), true);
    eq(NameGuess.controllers(List.of("getListApi", "save", "")), "[]");
    eq(NameGuess.methods("getOrderItemListApi", "OrderItemController", List.of("selectItemList", "saveItem", "detail")), "[selectItemList]");
    eq(NameGuess.methods("orderItemApi", "OrderItemController", List.of("a", "b")), "[a, b]");
    System.out.println("AiLinksCheck " + count + " ok");
  }
}
