package com.sgsbarber.config;

import com.sgsbarber.model.UserModel;
import com.sgsbarber.repository.UserRepository;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import java.io.IOException;
import java.util.Set;

/** First-stage session guard. The existing demo filter remains mandatory. */
@Configuration
@Profile("render")
public class ApiSessionConfig implements WebMvcConfigurer {
    private final UserRepository users;
    public ApiSessionConfig(UserRepository users) { this.users = users; }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new SessionGuard(users)).addPathPatterns("/api/**");
    }

    static final class SessionGuard implements HandlerInterceptor {
        private final UserRepository users;
        private static final Set<String> PUBLIC_READS = Set.of("/api/services", "/api/barbers", "/api/ratings");
        SessionGuard(UserRepository users) { this.users = users; }

        @Override
        public boolean preHandle(HttpServletRequest req, HttpServletResponse res, Object handler) throws IOException {
            String path = req.getRequestURI().substring(req.getContextPath().length());
            String method = req.getMethod();
            if ("OPTIONS".equals(method)) return true;
            if ("POST".equals(method) && Set.of("/api/auth/login", "/api/auth/register", "/api/auth/logout").contains(path)) return true;
            // These existing catalog routes remain behind the separate demo password.
            // Do not remove RenderDemoAccess until their responses are sanitized.
            if ("GET".equals(method) && PUBLIC_READS.contains(path)) return true;
            var session = req.getSession(false);
            if (session == null || !(session.getAttribute("SGS_USER_ID") instanceof Long id)) return reject(res, 401);
            UserModel user = users.findById(id).orElse(null);
            if (user == null || !Boolean.TRUE.equals(user.getActive())) {
                session.invalidate();
                return reject(res, 401);
            }
            String role = user.getRole();
            session.setAttribute("SGS_USER_ROLE", role);
            if (!Set.of("client", "barber", "admin").contains(role == null ? "" : role)) return reject(res, 403);
            // Deny direct account management to ordinary users, including encoded paths.
            Object pattern = req.getAttribute(org.springframework.web.servlet.HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE);
            if (path.equals("/api/users") || path.startsWith("/api/users/") || String.valueOf(pattern).startsWith("/api/users")) {
                if (!"admin".equals(role)) return reject(res, 403);
            }
            return true;
        }

        private boolean reject(HttpServletResponse res, int status) throws IOException {
            res.setStatus(status);
            res.setContentType("application/json;charset=UTF-8");
            res.setHeader("Cache-Control", "no-store");
            res.getWriter().write(status == 401 ? "{\"message\":\"Sessao nao autenticada.\"}" : "{\"message\":\"Acesso nao autorizado.\"}");
            return false;
        }
    }
}
