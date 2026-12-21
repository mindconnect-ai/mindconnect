package ai.mindconnect.agent.host.namespace;

import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.namespace.port.out.NamespacePurge;
import ai.mindconnect.namespace.port.out.UserEmailResolver;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.vectorstore.port.in.VectorStoreService;

import java.util.List;
import java.util.function.Supplier;

/**
 * What a server adds to the namespaces: the address behind a user id, the purges of the host's own
 * parts, asked at deletion because they are made after the runtime, then the vector stores' purge.
 * The stores know no namespaces and the namespaces no stores, so it is contributed here, where both
 * are known. It runs as the system: who may delete the namespace the namespaces have checked
 * already, and the deleted namespace is not entered, which would seed it once more.
 */
public final class NamespaceHostPlugin implements Plugin {

    private final UserEmailResolver userEmailResolver;
    private final Supplier<List<NamespacePurge>> hostPurges;

    public NamespaceHostPlugin(UserEmailResolver userEmailResolver, Supplier<List<NamespacePurge>> hostPurges) {
        this.userEmailResolver = userEmailResolver;
        this.hostPurges = hostPurges;
    }

    @Override
    public String name() {
        return "namespace-host";
    }

    @Override
    public void install(PluginRegistry registry) {
        registry.provide(UserEmailResolver.class, () -> userEmailResolver);
        registry.contribute(NamespacePurge.class,
                namespace -> hostPurges.get().forEach(purge -> purge.purge(namespace)));
        registry.contribute(NamespacePurge.class, namespace -> registry.find(VectorStoreService.class)
                .ifPresent(stores -> {
                    Runnable purge = () -> stores.purge(namespace);
                    registry.find(ScopeSupplier.class).ifPresentOrElse(scope -> scope.runAsSystem(purge), purge);
                }));
    }
}
