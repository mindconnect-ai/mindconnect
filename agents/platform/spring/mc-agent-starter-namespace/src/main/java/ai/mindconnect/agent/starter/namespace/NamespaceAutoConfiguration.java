package ai.mindconnect.agent.starter.namespace;

import ai.mindconnect.agent.starter.session.setting.PropertySetting;
import ai.mindconnect.namespace.port.in.HostNamespaceResolver;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.agent.starter.session.StrictScope;
import ai.mindconnect.namespace.domain.Email;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.security.TokenGroupClaim;
import ai.mindconnect.namespace.plugin.NamespacePlugin;
import ai.mindconnect.namespace.port.out.NamespacePurge;
import ai.mindconnect.vectorstore.port.in.VectorStoreService;
import ai.mindconnect.agent.scope.ThreadBoundScopeSupplier;
import java.util.Optional;
import ai.mindconnect.namespace.port.out.UserEmailResolver;
import ai.mindconnect.user.domain.User;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.autoconfigure.security.SecurityProperties;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.core.Ordered;
import org.springframework.core.env.Environment;

import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * Namespaces for a server: where the namespace of a request comes from, who
 * may work in which, and that the {@link ThreadBoundScopeSupplier} every store reads is strict ({@link StrictScope}).
 *
 * <p>The namespace store is installation-wide and lives in the runtime, as a
 * {@link NamespacePlugin}, because the runtime resolves a namespace's variables;
 * the runtime installs it with every other. The runtime finds {@link NamespaceToolPaths} on the class path
 * through this starter. A request is somebody's only where the persistence starter keeps the users
 * ({@link PropertySetting#hasUserStore}).
 */
@AutoConfiguration
public class NamespaceAutoConfiguration {

    /**
     * Where this server works: a {@link Scope} bound per request and per queued task.
     * It is <b>strict</b>: a thread that touches a store without a bound scope fails
     * instead of quietly working in the default namespace, because on a server that
     * silence is a leak between namespaces; start-up routines bind
     * {@code mindconnect.namespace} explicitly. The session starter makes the scope supplier.
     */
    @Bean
    StrictScope strictScope() {
        return new StrictScope();
    }

    /**
     * What the host adds to the namespaces: the address behind a user id, a bean an application may
     * replace; the purges of the application's beans, such as the MCP gateway's, made after the runtime
     * and so asked at deletion; then the vector stores' purge. The stores know no namespaces and the
     * namespaces no stores, so it is contributed here, where both are known. It runs as the system: who
     * may delete the namespace the namespaces have checked already, and the stores ask for a manager of
     * the namespace they purge; the deleted namespace is not entered, which would seed it once more.
     */
    @Bean
    Plugin namespaceHost(UserEmailResolver userEmailResolver, ObjectProvider<NamespacePurge> purges) {
        return new Plugin() {
            @Override
            public String name() {
                return "namespace-host";
            }

            @Override
            public void install(PluginRegistry registry) {
                registry.provide(UserEmailResolver.class, () -> userEmailResolver);
                registry.contribute(NamespacePurge.class,
                        namespace -> purges.orderedStream().forEach(purge -> purge.purge(namespace)));
                registry.contribute(NamespacePurge.class, namespace -> registry.find(VectorStoreService.class)
                        .ifPresent(stores -> {
                            Runnable purge = () -> stores.purge(namespace);
                            registry.find(ScopeSupplier.class).ifPresentOrElse(scope -> scope.runAsSystem(purge), purge);
                        }));
            }
        };
    }

    /**
     * Namespaces list people by e-mail; a request carries a user id. The runtime's
     * users are asked per call because the runtime is made after this bean.
     */
    @Bean
    @ConditionalOnMissingBean
    UserEmailResolver userEmailResolver(ObjectProvider<LocalManagementRuntime> runtime, Environment environment) {
        boolean users = PropertySetting.hasUserStore(environment, getClass().getClassLoader());
        return id -> Optional.ofNullable(users ? runtime.getIfAvailable() : null)
                .flatMap(found -> found.userService().findUser(id))
                .map(User::email)
                .flatMap(Email::parse);
    }

    /** Before Spring Security ({@code -100}): matchers must see the path without the prefix. */
    @Bean
    @ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
    FilterRegistrationBean<NamespacePathFilter> namespacePathFilter() {
        FilterRegistrationBean<NamespacePathFilter> registration = new FilterRegistrationBean<>(new NamespacePathFilter());
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE + 10);
        registration.setName("namespacePathFilter");
        return registration;
    }

    /**
     * Right after Spring Security: the authentication is known, the scope can be
     * bound, with the caller's token groups where a {@link TokenGroupClaim} reads them. A
     * {@link HostNamespaceResolver} bean makes the address bar decide where the work happens.
     */
    @Bean
    @ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
    FilterRegistrationBean<ScopeBindingFilter> scopeBindingFilter(ScopeSupplier scope, LocalManagementRuntime runtime,
                                                                  Environment environment,
                                                                  ObjectProvider<HostNamespaceResolver> hosts,
                                                                  ObjectProvider<TokenGroupClaim> tokenGroupClaim) {
        boolean users = PropertySetting.hasUserStore(environment, getClass().getClassLoader());
        FilterRegistrationBean<ScopeBindingFilter> registration = new FilterRegistrationBean<>(
                new ScopeBindingFilter(scope, runtime.namespaceService(), users ? runtime.userService() : null,
                        hosts.getIfAvailable(HostNamespaceResolver::none), tokenGroupClaim.getIfAvailable()));
        registration.setOrder(SecurityProperties.DEFAULT_FILTER_ORDER + 10);
        registration.setName("scopeBindingFilter");
        return registration;
    }
}
