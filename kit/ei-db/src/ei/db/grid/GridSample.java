package ei.db.grid;

/** 창을 처음 열 때 채워 두는 DTO 와 견줄 columnDefs. 둘은 일부러 몇 군데가 다르다. */
public final class GridSample {
  private GridSample() {}

  public static final String DTO = """
      public class PurchaseOrderDto {

        private Long orderId;

        /** 발주번호 */
        private String orderNo;

        /** 품번 */
        private String partNo;

        /** 협력사 */
        private VendorDto vendor;

        /** 수량 */
        private Integer qty;

        /** 단가 */
        private BigDecimal unitPrice;

        /** 상태 */
        private OrderStatus status;

        /** 납기일 */
        private LocalDate dueDate;

        /** 긴급 */
        private String urgentYn;

        /** 첨부 */
        private List<String> files;

        /** 등록일시 */
        private LocalDateTime createdAt;

        private String remark;
      }

      class VendorDto {
        /** 협력사 코드 */
        private String code;
        /** 협력사명 */
        private String name;
      }

      enum OrderStatus { DRAFT, ORDERED, RECEIVED }
      """;

  public static final String COLUMNS = """
      const columnDefs = [
        { field: 'orderNo', headerName: '발주번호' },
        { field: 'partNumber', headerName: '품번' },
        { field: 'vendor.name', headerName: '협력사' },
        { field: 'qty', headerName: '수량', valueFormatter: (params) => formatNumber(params.value) },
        { field: 'unitprice', headerName: '단가' },
        {
          colId: 'amount',
          headerName: '금액',
          valueGetter: (params) => params.data?.qty * params.data?.price,
        },
        { field: 'dueDate', headerName: '납기일' },
      ];
      """;
}
