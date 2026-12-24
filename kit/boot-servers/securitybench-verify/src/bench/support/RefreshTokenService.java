package bench.support;

import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Base64;

/** 작업대 「JWT ▸ 리프레시 토큰을 DB 에 저장하기」 예제와 같은 클래스. */
public class RefreshTokenService {

    private static final int TOKEN_BYTES = 32;
    private static final int EXPIRE_DAYS = 14;

    private final SecureRandom random = new SecureRandom();
    private final RefreshTokenMapper refreshTokenMapper;

    public RefreshTokenService(RefreshTokenMapper refreshTokenMapper) {
        this.refreshTokenMapper = refreshTokenMapper;
    }

    @Transactional
    public String issue(String userId) {
        byte[] bytes = new byte[TOKEN_BYTES];
        random.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        refreshTokenMapper.insertToken(hash(token), userId, LocalDateTime.now(ZoneOffset.UTC).plusDays(EXPIRE_DAYS));
        return token;
    }

    @Transactional(noRollbackFor = BadCredentialsException.class)
    public String use(String token) {
        String hash = hash(token);
        int updated = refreshTokenMapper.useToken(hash, LocalDateTime.now(ZoneOffset.UTC));
        String userId = refreshTokenMapper.selectUserId(hash);
        if (updated == 1) {
            return userId;
        }
        if (userId != null) {
            refreshTokenMapper.deleteByUser(userId);
        }
        throw new BadCredentialsException("리프레시 토큰이 맞지 않습니다.");
    }

    private static String hash(String token) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8));
            return Base64.getEncoder().encodeToString(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
