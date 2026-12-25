package ei.db.front;

import java.util.List;

/** 본뜰 파일 고르기 점검. */
public final class SamplesCheck {
  public static void main(String[] args) {
    List<Samples.File> files = List.of(f("/p/web/src/views/order/OrderForm.vue", 6000), f("/p/web/src/views/order/OrderList.vue", 9000), f("/p/web/src/views/item/ItemList.vue", 5000),
      f("/p/web/src/views/order/OrderDetail.vue", 6000), f("/p/web/src/views/order/components/OrderGrid.vue", 6000), f("/p/web/src/views/Login.vue", 6000), f("/p/web/src/views/big/BigList.vue", 90000),
      f("/p/api/src/main/java/a/OrderController.java", 5000), f("/p/web/src/App.vue", 6000));
    eq(Samples.best(files, "재고 조회 화면 새로 만들어줘", 2), List.of("/p/web/src/views/item/ItemList.vue", "/p/web/src/views/order/OrderList.vue"));
    eq(Samples.best(files, "재고 상세 화면 만들어줘", 1), List.of("/p/web/src/views/order/OrderDetail.vue"));
    eq(Samples.best(files, "재고 등록 화면 만들어줘", 1), List.of("/p/web/src/views/order/OrderForm.vue"));
    eq(Samples.best(List.of(f("/p/a/CommonController.java", 5000), f("/p/a/OrderController.java", 5000), f("/p/a/OrderService.java", 5000)), "재고 API 만들어줘", 3), List.of("/p/a/OrderController.java"));
    eq(Samples.best(List.of(), "재고 화면", 3), List.of());
    System.out.println("SamplesCheck 통과");
  }

  private static Samples.File f(String path, int size) { return new Samples.File(path, size); }

  private static void eq(Object a, Object b) { if (!a.equals(b)) throw new AssertionError(a + " != " + b); }
}
