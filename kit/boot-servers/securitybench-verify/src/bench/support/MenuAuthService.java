package bench.support;

/** 「메뉴 권한 테이블과 확인 서비스」 예제의 서비스. Harness 가 빈으로 넣는다. */
public class MenuAuthService {
    private final MenuAuthMapper menuAuthMapper;

    public MenuAuthService(MenuAuthMapper menuAuthMapper) {
        this.menuAuthMapper = menuAuthMapper;
    }

    public boolean can(String userId, String menuId, String action) {
        MenuAuth auth = menuAuthMapper.selectAuth(userId, menuId);
        if (auth == null) {
            return false;
        }
        switch (action) {
            case "READ": return "Y".equals(auth.getReadYn());
            case "CREATE": return "Y".equals(auth.getCreateYn());
            case "UPDATE": return "Y".equals(auth.getUpdateYn());
            case "DELETE": return "Y".equals(auth.getDeleteYn());
            default: return false;
        }
    }
}
