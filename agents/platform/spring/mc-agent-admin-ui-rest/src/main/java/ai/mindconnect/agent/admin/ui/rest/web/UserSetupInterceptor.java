package ai.mindconnect.agent.admin.ui.rest.web;

import ai.mindconnect.agent.api.service.connection.UserSetupService;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.security.SecurityCurrentUserResolver;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.servlet.HandlerInterceptor;

import java.util.Objects;

/** Admin UI setup: runs the user setup checks once per signed-in session. */
public class UserSetupInterceptor implements HandlerInterceptor {

    static final String CHECKED_SESSION_ATTRIBUTE = "mindconnect.setup.checked";

    private final UserSetupService setup;

    public UserSetupInterceptor(UserSetupService setup) {
        this.setup = Objects.requireNonNull(setup, "setup");
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        HttpSession session = request.getSession(false);
        if (session == null || session.getAttribute(CHECKED_SESSION_ATTRIBUTE) != null) {
            return true;
        }
        UserId user = SecurityCurrentUserResolver
                .userIdOf(SecurityContextHolder.getContext().getAuthentication()).orElse(null);
        if (user == null) {
            return true;
        }
        session.setAttribute(CHECKED_SESSION_ATTRIBUTE, Boolean.TRUE);
        setup.refreshSetupNotices(user);
        return true;
    }
}
