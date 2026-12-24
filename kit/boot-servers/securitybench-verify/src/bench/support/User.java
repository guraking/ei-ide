package bench.support;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class User {
    private String userId;
    private String password;
    private String userNm;
    private String deptCd;
    private String useYn;
    private String lockYn;
    private int failCnt;
    private LocalDateTime pwdChgDt;
    private LocalDateTime lastLoginDt;
}
