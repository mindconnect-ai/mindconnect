package ai.mindconnect.namespace.access.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.port.in.AccessPolicy;
import ai.mindconnect.agent.access.port.in.PrincipalResolver;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.llm.gateway.port.in.LlmEmbeddingGateway;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.LlmConfigId;
import ai.mindconnect.llm.management.port.out.LlmConfigRepository;
import ai.mindconnect.namespace.adapter.memory.InMemoryNamespaceRepository;
import ai.mindconnect.namespace.domain.AccessGrant;
import ai.mindconnect.namespace.port.in.NamespaceService;
import ai.mindconnect.namespace.service.DefaultNamespaceService;
import ai.mindconnect.namespace.access.check.AccessCheck;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.vectorstore.domain.StoreScope;
import ai.mindconnect.vectorstore.domain.VectorStoreDefinition;
import ai.mindconnect.vectorstore.domain.VectorStoreTemplate;
import ai.mindconnect.vectorstore.plugin.VectorStorePlugin;
import ai.mindconnect.vectorstore.port.in.VectorStoreService;

/**
 * End to end with the default policy: the vector store service the registry hands out asks the guard about a
 * chat's store with its owner, and tells the follower that very store — so its owner, who manages nothing
 * else, deletes it, and the grants on its name go with it.
 */
class OwnStoreGrantsTest {

    private static final Namespace ACME = new Namespace("acme");
    private static final UserId CAROL = UserId.of("carol");
    private static final UserId DAVE = UserId.of("dave");
    private static final String DAVES_STORE = "session-daves-chat";

    @Test
    void an_owner_deletes_their_own_chat_store_and_its_grants_are_gone() {
        NamespaceService namespaces = new DefaultNamespaceService(new InMemoryNamespaceRepository(), Namespace.DEFAULT);
        namespaces.create(ACME.value(), "Acme", CAROL);
        namespaces.changeAccess(ACME, ns -> ns
                .withGrant(AccessGrant.of(AccessGrant.Kind.VECTOR_STORE, DAVES_STORE, Set.of("group:support"))));
        ScopeSupplier scope = ScopeSupplier.withHome(ACME);
        DefaultPluginRegistry registry = new DefaultPluginRegistry();
        registry.provide(ScopeSupplier.class, () -> scope);
        registry.provide(NamespaceService.class, () -> namespaces);
        registry.provide(PrincipalResolver.class, () -> new GroupPrincipalResolver(
                List.of(new NamespaceGroupProvider(() -> Optional.of(namespaces), false))));
        registry.provide(AccessPolicy.class, () -> new RuleAccessPolicy(DefaultAccessRules.of(false), List.of()));
        registry.provide(LlmEmbeddingGateway.class, () -> request -> List.of());
        registry.provide(LlmConfigRepository.class, () -> new NoConfigs());
        ScopedAccessGuard.hookInto(registry);
        AccessCheck.install(registry);
        registry.install(new VectorStorePlugin());
        VectorStoreService stores = registry.get(VectorStoreService.class);
        stores.saveDefinition(VectorStoreDefinition.fromTemplate(DAVES_STORE, VectorStoreTemplate.of("default",
                "embeddings"), StoreScope.session(SessionId.of("daves-chat")), Optional.of(DAVE)));

        scope.runIn(Scope.of(ACME, DAVE), () -> stores.deleteDefinition(DAVES_STORE));

        assertThat(stores.findDefinition(DAVES_STORE)).isEmpty();
        assertThat(namespaces.findNamespace(ACME).orElseThrow().grants()).isEmpty();
    }

    private static final class NoConfigs implements LlmConfigRepository {
        @Override public Optional<LlmConfig> findById(LlmConfigId id) { return Optional.empty(); }
        @Override public Optional<LlmConfig> findByName(String name) { return Optional.empty(); }
        @Override public List<LlmConfig> findAll() { return List.of(); }
        @Override public void save(LlmConfig config) { }
        @Override public void deleteById(LlmConfigId id) { }
    }
}
