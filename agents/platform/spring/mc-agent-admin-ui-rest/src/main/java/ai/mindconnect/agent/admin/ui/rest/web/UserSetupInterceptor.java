package ai.mindconnect.agent.admin.ui.rest.web;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.admin.ui.shell.AdminLayout;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.security.SecurityCurrentUserResolver;
import ai.mindconnect.credentials.port.in.ConnectionService;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.servlet.HandlerInterceptor;

import java.util.Objects;

/**
 * Admin UI setup: brings the user's "still to connect" notices up to date once per signed-in session — on a
 * request's own dispatch, not on the error page of one that was refused, which runs without the request's scope.
 */
public class UserSetupInterceptor implements HandlerInterceptor {

    static final String CHECKED_SESSION_ATTRIBUTE = "mindconnect.setup.checked";

    private final ManagementRuntime runtime;

    public UserSetupInterceptor(ManagementRuntime runtime) {
        this.runtime = Objects.requireNonNull(runtime, "runtime");
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        HttpSession session = request.getSession(false);
        if (request.getDispatcherType() == DispatcherType.ERROR || session == null || session.getAttribute(CHECKED_SESSION_ATTRIBUTE) != null) {
            return true;
        }
        UserId user = SecurityCurrentUserResolver
                .userIdOf(SecurityContextHolder.getContext().getAuthentication()).orElse(null);
        if (user == null) {
            return true;
        }
        session.setAttribute(CHECKED_SESSION_ATTRIBUTE, Boolean.TRUE);
        runtime.find(ConnectionService.class)
                .ifPresent(service -> service.updateSetupNotices(user, AdminLayout.PROFILE_URL));
        return true;
    }
}
