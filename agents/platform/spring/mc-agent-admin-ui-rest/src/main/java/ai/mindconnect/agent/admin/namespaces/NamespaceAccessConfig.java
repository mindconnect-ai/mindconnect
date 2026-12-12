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
 * Admin UI namespaces: puts NamespaceAccessInterceptor in front of every request, built lazily
 * once the namespace beans exist.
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

    @Bean
    NamespaceCreatorPolicy namespaceCreatorPolicy(ObjectProvider<PluginRegistry> registry) {
        return NamespaceCreatorPolicy.asking(() -> Optional.ofNullable(registry.getIfAvailable())
                .flatMap(found -> found.find(AccessGuard.class)));
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new Deferred());
    }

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
            return false;
        }
    }
}
