package ai.mindconnect.adminui.ui;

import ai.mindconnect.extension.port.in.ExtensionService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.util.Optional;

/**
 * An extension switched off in the namespace at hand takes its screens and
 * its API with it: a request to a route its manifest names — under
 * {@code /admin/<id>/}, {@code /ext/<id>/} or {@code /api/<id>/} — is
 * answered 404, so a bookmark does not reach a page whose menu entry has
 * gone, nor a script an endpoint that is off. Whether the
 * caller may open the route at all is the access interceptor's question,
 * asked before this one.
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

    static final class Guard implements HandlerInterceptor {
        private final ExtensionService extensionService;

        Guard(ExtensionService extensionService) {
            this.extensionService = extensionService;
        }

        @Override
        public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
                throws java.io.IOException {
            Optional<ExtensionService.Status> owner;
            try {
                owner = extensionService.routeOwner(request.getRequestURI());
            } catch (IllegalStateException noScope) {
                return true;   // nothing bound, nothing decided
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
