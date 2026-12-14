package ai.mindconnect.agent.starter.mcp;

import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.scope.ThreadBoundScopeSupplier;
import ai.mindconnect.mcp.gateway.adapter.encryption.EncryptingMcpServerRepository;
import ai.mindconnect.mcp.gateway.port.out.McpServerRepository;
import ai.mindconnect.namespace.domain.NamespaceDefinition;
import ai.mindconnect.namespace.port.in.NamespaceService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ListableBeanFactory;
import org.springframework.context.ApplicationListener;
import org.springframework.context.event.ContextRefreshedEvent;

import java.util.List;

/**
 * Stores the values of every namespace's MCP registrations encrypted where they were written in
 * plain or in an earlier scheme, once the context is up: a registration nobody saves would keep
 * them in plain for good. Without an encryption key the repository is no
 * {@link EncryptingMcpServerRepository} and nothing happens. A namespace whose store cannot be read
 * keeps its values readable as they are.
 */
class McpServerValueEncryption implements ApplicationListener<ContextRefreshedEvent> {

    private static final Logger log = LoggerFactory.getLogger(McpServerValueEncryption.class);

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
        NamespaceService namespaceService = beanFactory.getBeanProvider(NamespaceService.class).getIfAvailable();
        List<Namespace> namespaces = namespaceService == null ? List.of(defaultNamespace)
                : namespaceService.getNamespaces().stream().map(NamespaceDefinition::id).toList();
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
