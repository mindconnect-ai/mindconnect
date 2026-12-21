package ai.mindconnect.agent.admin.ui.rest.web;

import java.io.IOException;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.web.servlet.HandlerInterceptor;

import ai.mindconnect.agent.admin.ui.extension.ExtensionRouteGuard;
import ai.mindconnect.extension.port.in.ExtensionService;

/**
 * Admin UI namespaces: answers 404 for the routes of an extension switched off in the current
 * namespace, and for an extension's route where no namespace is bound to ask, which on a server does
 * not happen: the scope is bound for every request and its async dispatch, and the error page's
 * unbound dispatch is no extension's route. A path no extension owns it leaves alone.
 */
public class ExtensionRouteInterceptor implements HandlerInterceptor {

    private final ExtensionRouteGuard guard;

    public ExtensionRouteInterceptor(ExtensionService extensionService) {
        this.guard = new ExtensionRouteGuard(extensionService);
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
            throws IOException {
        String notFound = guard.notFound(request.getRequestURI()).orElse(null);
        if (notFound == null) return true;
        response.sendError(HttpServletResponse.SC_NOT_FOUND, notFound);
        return false;
    }
}
