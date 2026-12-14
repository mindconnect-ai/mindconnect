package ai.mindconnect.agent.starter.namespace;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.scope.ThreadBoundScopeSupplier;
import ai.mindconnect.namespace.port.out.NamespacePurge;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.vectorstore.port.in.VectorStoreService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;

/** The vector stores' purge comes with the starter's host plugin, and a runtime without stores still purges. */
class VectorStorePurgeTest {

    private static PluginRegistry runtimeWithTheNamespaceHost() {
        PluginRegistry registry = new DefaultPluginRegistry();
        registry.install(new NamespaceAutoConfiguration().namespaceHost(id -> Optional.empty(),
                new StaticListableBeanFactory().getBeanProvider(NamespacePurge.class)));
        return registry;
    }

    @Test
    void the_purge_is_there_and_tolerates_a_runtime_without_vector_stores() {
        PluginRegistry registry = runtimeWithTheNamespaceHost();
        registry.start();

        assertThat(registry.all(NamespacePurge.class)).isNotEmpty();
        assertThatCode(() -> registry.all(NamespacePurge.class).forEach(purge -> purge.purge(new Namespace("gone"))))
                .doesNotThrowAnyException();
    }

    /** The checked stores ask for a manager of the purged namespace, which the system is; the namespace is not entered. */
    @Test
    void the_stores_are_purged_as_the_system() {
        Namespace gone = new Namespace("gone");
        Namespace elsewhere = new Namespace("elsewhere");
        ThreadBoundScopeSupplier scope = ScopeSupplier.strict();
        List<Scope> purgedIn = new ArrayList<>();
        VectorStoreService stores = mock(VectorStoreService.class);
        doAnswer(call -> purgedIn.add(scope.get())).when(stores).purge(any());
        PluginRegistry registry = runtimeWithTheNamespaceHost();
        registry.provide(ScopeSupplier.class, () -> scope);
        registry.provide(VectorStoreService.class, () -> stores);
        registry.start();

        scope.runIn(Scope.of(elsewhere, UserId.of("creator")),
                () -> registry.all(NamespacePurge.class).forEach(purge -> purge.purge(gone)));

        assertThat(purgedIn).containsExactly(Scope.system(elsewhere));
    }
}
