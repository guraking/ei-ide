package bench.support;

import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;

@Getter
@Setter
public class Po {
    private String poNo;
    private String vendorCd;
    private String status;
    private BigDecimal amount;
}
