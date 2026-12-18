package ai.mindconnect.agent.starter.mcp;

import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.scope.ThreadBoundScopeSupplier;
import ai.mindconnect.mcp.gateway.adapter.encryption.EncryptingMcpServerRepository;
import ai.mindconnect.mcp.gateway.port.out.McpServerRepository;
import ai.mindconnect.namespace.domain.NamespaceDefinition;
import ai.mindconnect.namespace.port.in.NamespaceService;
import ai.mindconnect.plugin.PluginRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ListableBeanFactory;
import org.springframework.context.ApplicationListener;
import org.springframework.context.event.ContextRefreshedEvent;
import org.springframework.util.ClassUtils;

import java.util.List;

/**
 * Stores the values of every namespace's MCP registrations encrypted where they were written in
 * plain or in an earlier scheme, once the context is up: a registration nobody saves would keep
 * them in plain for good. Without an encryption key the repository is no
 * {@link EncryptingMcpServerRepository} and nothing happens. A namespace whose store cannot be read
 * keeps its values readable as they are. The namespaces are the runtime's where the namespace starter is
 * there, the default one alone otherwise.
 */
class McpServerValueEncryption implements ApplicationListener<ContextRefreshedEvent> {

    private static final Logger log = LoggerFactory.getLogger(McpServerValueEncryption.class);
    /** Named, not referenced: this starter does not depend on it. */
    private static final String NAMESPACE_STARTER = "ai.mindconnect.agent.starter.namespace.NamespaceAutoConfiguration";

    private final ListableBeanFactory beanFactory;
    private final Namespace defaultNamespace;

    McpServerValueEncryption(ListableBeanFactory beanFactory, Namespace defaultNamespace) {
        this.beanFactory = beanFactory;
        this.defaultNamespace = defaultNamespace;
    }

    @Override
    public void onApplicationEvent(ContextRefreshedEvent event) {
        if (!(beanFactory.getBeanProvider(McpServerRepository.class).getIfAvailable()
                instanceof EncryptingMcpServerRepository repository)) {
            return;
        }
        ScopeSupplier scope = beanFactory.getBeanProvider(ScopeSupplier.class).getIfAvailable(ScopeSupplier::local);
        List<Namespace> namespaces = !ClassUtils.isPresent(NAMESPACE_STARTER, getClass().getClassLoader())
                ? List.of(defaultNamespace)
                : beanFactory.getBean(PluginRegistry.class).get(NamespaceService.class)
                .getNamespaces().stream().map(NamespaceDefinition::id).toList();
        if (scope instanceof ThreadBoundScopeSupplier bound) {
            namespaces.forEach(namespace -> bound.runIn(Scope.system(namespace), () -> encrypt(repository, namespace)));
        } else {
            encrypt(repository, scope.namespace());
        }
    }

    private static void encrypt(EncryptingMcpServerRepository repository, Namespace namespace) {
        try {
            int rewritten = repository.encryptStoredValues();
            if (rewritten > 0) {
                log.info("The env and header values of {} MCP server(s) in namespace '{}' are now stored encrypted",
                        rewritten, namespace.value());
            }
        } catch (RuntimeException e) {
            log.warn("Could not store the MCP server values of namespace '{}' encrypted", namespace.value(), e);
        }
    }
}
