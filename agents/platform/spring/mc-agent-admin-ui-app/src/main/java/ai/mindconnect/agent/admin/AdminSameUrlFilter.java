package ai.mindconnect.agent.admin;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.util.List;

/**
 * Admin UI: the address of a screen whose endpoints still live under {@code /admin/api/**} or
 * {@code /chat/api/**} is forwarded there, for the browser loading it and for the SPA fetching it;
 * the router answers the first with the SPA shell and the second with the page.
 */
@Component
@Order(0)
public class AdminSameUrlFilter extends org.springframework.web.filter.OncePerRequestFilter {

    private static final List<String> LEGACY_SECTIONS = List.of(
            "/admin/agents", "/admin/sessions", "/admin/tools", "/admin/skills",
            "/admin/llm-configs", "/admin/migrations", "/admin/api-explorer", "/admin/profile",
            "/admin/namespaces", "/admin/memories");

    private static final List<String> CHAT_SECTION = List.of("/chat");

    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res,
                                    FilterChain chain) throws ServletException, IOException {
        if ("GET".equals(req.getMethod())) {
            String path = req.getRequestURI();
            if (matches(path, CHAT_SECTION) && !path.startsWith("/chat/api")) {
                req.getRequestDispatcher("/chat/api" + path.substring("/chat".length())).forward(req, res);
                return;
            }
            if (matches(path, LEGACY_SECTIONS)) {
                req.getRequestDispatcher("/admin/api" + path.substring("/admin".length())).forward(req, res);
                return;
            }
        }
        chain.doFilter(req, res);
    }

    private static boolean matches(String path, List<String> prefixes) {
        return prefixes.stream().anyMatch(p -> path.equals(p) || path.startsWith(p + "/"));
    }
}
