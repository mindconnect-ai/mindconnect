package ai.mindconnect.agent.starter.session;

import java.util.List;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.SmartLifecycle;

import ai.mindconnect.agent.plugin.toolregistry.ToolRegistryPlugin;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.scope.StartupScope;
import ai.mindconnect.common.crypto.SecretCipher;
import ai.mindconnect.llm.management.port.out.LlmConfigRepository;
import ai.mindconnect.namespace.domain.NamespaceDefinition;
import ai.mindconnect.namespace.port.in.NamespaceService;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.vectorstore.port.in.VectorStoreService;

/**
 * The runtime takes up its work once the context is up, in the start-up namespace where nobody acts, and in
 * this order: the tools bind their providers, which are made with the application's own beans; the turns an
 * earlier process left run; what an earlier encryption scheme stored is stored in the current one, in every
 * namespace. Not while the runtime is built inside the context: its tools would find beans half made. In the
 * last phase, as the context's own refresh listeners did: after the web server is up.
 */
final class RuntimeStart implements SmartLifecycle {

    private final PluginRegistry registry;
    private final ScopeSupplier scope;
    private final Namespace startup;
    private final ObjectProvider<SecretCipher> encryption;
    private final ObjectProvider<NamespaceService> namespaces;
    private volatile boolean running;

    /** @param namespaces the namespaces where the application has them; the start-up namespace alone otherwise */
    RuntimeStart(PluginRegistry registry, ScopeSupplier scope, Namespace startup,
                 ObjectProvider<SecretCipher> encryption, ObjectProvider<NamespaceService> namespaces) {
        this.registry = registry;
        this.scope = scope;
        this.startup = startup;
        this.encryption = encryption;
        this.namespaces = namespaces;
    }

    @Override
    public void start() {
        StartupScope.run(scope, startup, () -> registry.get(ToolRegistryPlugin.class).warmUp());
        StartupScope.run(scope, startup, registry::startWork);
        // The stores are asked only where there is a key: without one nothing is stored encrypted.
        encryption.ifAvailable(key -> {
            NamespaceService namespaceService = namespaces.getIfAvailable();
            new StoredSecretRewrite(key, registry.get(LlmConfigRepository.class), registry.get(VectorStoreService.class),
                    scope).rewriteIn(namespaceService == null ? List.of(startup)
                    : namespaceService.getNamespaces().stream().map(NamespaceDefinition::id).toList());
        });
        running = true;
    }

    /** The work ends when the runtime closes, with the context. */
    @Override
    public void stop() {
        running = false;
    }

    @Override
    public boolean isRunning() {
        return running;
    }
}
