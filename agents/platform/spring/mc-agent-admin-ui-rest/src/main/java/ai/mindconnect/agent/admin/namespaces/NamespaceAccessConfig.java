package ai.mindconnect.agent.admin.namespaces;

import ai.mindconnect.agent.access.port.in.AccessGuard;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.extension.port.in.ExtensionService;
import ai.mindconnect.namespace.port.in.NamespaceService;
import ai.mindconnect.plugin.PluginRegistry;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.util.Optional;

/**
 * Puts {@link NamespaceAccessInterceptor} in front of every request this app
 * handles, but only where there are namespaces to have roles in; without them
 * whoever is in, shapes.
 *
 * <p>Whether there are namespaces is asked per request: this class is
 * component-scanned before the auto-configurations that define
 * {@link NamespaceService} and {@link ScopeSupplier}, so a
 * {@code @ConditionalOnBean} could never match.
 */
@Configuration(proxyBeanMethods = false)
public class NamespaceAccessConfig implements WebMvcConfigurer {

    private final ObjectProvider<NamespaceService> namespaces;
    private final ObjectProvider<ScopeSupplier> scope;
    private final ObjectProvider<ExtensionService> extensions;

    public NamespaceAccessConfig(ObjectProvider<NamespaceService> namespaces, ObjectProvider<ScopeSupplier> scope,
                                 ObjectProvider<ExtensionService> extensions) {
        this.namespaces = namespaces;
        this.scope = scope;
        this.extensions = extensions;
    }

    /** Who may create a namespace, as the runtime's access guard answers once the registry is there. */
    @Bean
    NamespaceCreatorPolicy namespaceCreatorPolicy(ObjectProvider<PluginRegistry> registry) {
        return NamespaceCreatorPolicy.asking(() -> Optional.ofNullable(registry.getIfAvailable())
                .flatMap(found -> found.find(AccessGuard.class)));
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new Deferred());
    }

    /**
     * The guard, built on the first request that finds both beans — by then the
     * context is complete. Without them there is nothing to guard and every
     * request passes.
     */
    final class Deferred implements HandlerInterceptor {

        private volatile NamespaceAccessInterceptor guard;

        @Override
        public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
                throws Exception {
            NamespaceAccessInterceptor current = guard();
            return current == null || current.preHandle(request, response, handler);
        }

        NamespaceAccessInterceptor guard() {
            NamespaceAccessInterceptor current = guard;
            if (current != null) return current;
            NamespaceService service = namespaces.getIfAvailable();
            ScopeSupplier supplier = scope.getIfAvailable();
            if (service == null || supplier == null) return null;
            current = new NamespaceAccessInterceptor(service, supplier, NamespaceAccessConfig.this::opensToUsers);
            guard = current;
            return current;
        }
    }

    private boolean opensToUsers(String path) {
        ExtensionService service = extensions.getIfAvailable();
        if (service == null) return false;
        try {
            return service.opensToUsers(path);
        } catch (IllegalStateException noScope) {
            return false;   // nothing bound, nothing opened
        }
    }
}
