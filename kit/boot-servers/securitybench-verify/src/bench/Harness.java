package bench;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextImpl;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.web.csrf.DefaultCsrfToken;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/** 예제 앱마다 붙는 확인 도구: X-Bench-User 로 로그인한 세션 만들기, 예제가 안 만든 주소는 200 OK 로 답하기. */
@Configuration
@org.springframework.context.annotation.Import({bench.support.MenuAuthService.class, OldJoin.class})
public class Harness {

    static final String USER = "X-Bench-User";
    static final String CSRF = "X-Bench-Csrf";
    static final String CSRF_VALUE = "bench-csrf-token";

    static UserDetails find(ObjectProvider<UserDetailsService> services, String id) {
        for (UserDetailsService s : services) {
            try {
                UserDetails u = s.loadUserByUsername(id);
                if (u != null) {
                    return u;
                }
            } catch (UsernameNotFoundException e) {
                // 예제가 사용자를 정하지 않았으면 아래 기본 사용자를 쓴다
            }
        }
        return org.springframework.security.core.userdetails.User.withUsername(id).password("{noop}1234").roles("admin".equals(id) ? "ADMIN" : "USER").build();
    }

    @Bean
    FilterRegistrationBean<OncePerRequestFilter> benchLogin(ObjectProvider<UserDetailsService> services) {
        FilterRegistrationBean<OncePerRequestFilter> bean = new FilterRegistrationBean<>(new OncePerRequestFilter() {
            @Override
            protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
                    throws ServletException, IOException {
                String id = req.getHeader(USER);
                if (id != null) {
                    UserDetails u = find(services, id);
                    req.getSession().setAttribute("SPRING_SECURITY_CONTEXT",
                            new SecurityContextImpl(new UsernamePasswordAuthenticationToken(u, null, u.getAuthorities())));
                }
                if (req.getHeader(CSRF) != null) {
                    req.getSession().setAttribute("org.springframework.security.web.csrf.HttpSessionCsrfTokenRepository.CSRF_TOKEN",
                            new DefaultCsrfToken("X-CSRF-TOKEN", "_csrf", CSRF_VALUE));
                }
                chain.doFilter(req, res);
            }
        });
        bean.setOrder(Ordered.HIGHEST_PRECEDENCE);
        return bean;
    }

    /** 예제가 JwtProvider 를 직접 만들지 않으면 이 빈을 쓴다. */
    @Bean
    bench.support.JwtProvider benchJwtProvider(org.springframework.core.env.Environment env) {
        return new bench.support.JwtProvider(env.getRequiredProperty("jwt.secret"), env.getProperty("jwt.access-minutes", Long.class, 30L));
    }

    /** 확인 코드에 「// DB 사용자」 가 있으면 TB_USER 로 로그인하는 UserDetailsService 와 BCrypt 를 넣는다. */
    @Configuration
    @ConditionalOnProperty(name = "bench.users")
    static class DbUsers {
        @Bean
        UserDetailsService loginUserService(bench.support.UserMapper mapper) {
            return id -> {
                bench.support.User u = mapper.selectUser(id);
                if (u == null) {
                    throw new UsernameNotFoundException(id);
                }
                return new bench.support.LoginUser(u, mapper.selectRoles(id));
            };
        }

        @Bean
        org.springframework.security.crypto.password.PasswordEncoder passwordEncoder() {
            return new org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder();
        }
    }

    @Bean
    bench.support.RefreshTokenService benchRefreshTokenService(bench.support.RefreshTokenMapper mapper) {
        return new bench.support.RefreshTokenService(mapper);
    }

    @RestController
    @ConditionalOnProperty(name = "bench.fallback", matchIfMissing = true)
    static class Fallback {
        @RequestMapping("/**")
        String ok() {
            return "OK";
        }
    }
}
