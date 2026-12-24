package bench.support;

import lombok.Data;

@Data
public class MenuAuth {
    private String menuId;
    private String readYn;
    private String createYn;
    private String updateYn;
    private String deleteYn;
}
