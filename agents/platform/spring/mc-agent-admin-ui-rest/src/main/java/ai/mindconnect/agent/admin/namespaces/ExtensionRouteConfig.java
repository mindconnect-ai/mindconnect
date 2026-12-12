package ai.mindconnect.agent.admin.namespaces;

import ai.mindconnect.extension.port.in.ExtensionService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.util.Optional;

/**
 * Admin UI namespaces: answers 404 for the routes of an extension switched off in the current
 * namespace.
 */
@Configuration(proxyBeanMethods = false)
public class ExtensionRouteConfig implements WebMvcConfigurer {

    private final ExtensionService extensionService;

    public ExtensionRouteConfig(ExtensionService extensionService) {
        this.extensionService = extensionService;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new Guard(extensionService));
    }

    public static final class Guard implements HandlerInterceptor {
        private final ExtensionService extensionService;

        public Guard(ExtensionService extensionService) {
            this.extensionService = extensionService;
        }

        @Override
        public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
                throws java.io.IOException {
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
}
