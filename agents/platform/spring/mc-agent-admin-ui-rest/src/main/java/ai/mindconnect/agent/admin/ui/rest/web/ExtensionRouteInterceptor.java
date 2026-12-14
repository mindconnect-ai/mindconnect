package ai.mindconnect.agent.admin.ui.rest.web;

import java.io.IOException;
import java.util.Optional;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.web.servlet.HandlerInterceptor;

import ai.mindconnect.extension.port.in.ExtensionService;

/**
 * Admin UI namespaces: answers 404 for the routes of an extension switched off in the current
 * namespace.
 */
public class ExtensionRouteInterceptor implements HandlerInterceptor {

    private final ExtensionService extensionService;

    public ExtensionRouteInterceptor(ExtensionService extensionService) {
        this.extensionService = extensionService;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
            throws IOException {
        Optional<ExtensionService.Status> owner;
        try {
            owner = extensionService.routeOwner(request.getRequestURI());
        } catch (IllegalStateException noScope) {
            return true;
        }
        if (owner.isPresent() && !owner.get().enabled()) {
            response.sendError(HttpServletResponse.SC_NOT_FOUND,
                    "'" + owner.get().manifest().name() + "' is switched off in this namespace");
            return false;
        }
        return true;
    }
}
