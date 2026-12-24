package bench.support;

import lombok.Getter;
import org.springframework.security.core.authority.AuthorityUtils;

import java.util.List;

/** 작업대 「DB 사용자로 로그인하기」 예제의 LoginUser 와 같다. */
@Getter
public class LoginUser extends org.springframework.security.core.userdetails.User {

    private final String userNm;
    private final String deptCd;

    public LoginUser(User user, List<String> roles) {
        super(user.getUserId(), user.getPassword(), "Y".equals(user.getUseYn()), true, true, "N".equals(user.getLockYn()),
                AuthorityUtils.createAuthorityList(roles.stream().map(r -> "ROLE_" + r).toArray(String[]::new)));
        this.userNm = user.getUserNm();
        this.deptCd = user.getDeptCd();
    }
}
