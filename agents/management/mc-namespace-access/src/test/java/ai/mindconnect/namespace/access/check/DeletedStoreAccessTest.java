package ai.mindconnect.namespace.access.check;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.port.in.AccessGrantFollower;
import ai.mindconnect.agent.access.port.in.AccessGuard;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.llm.gateway.port.in.LlmEmbeddingGateway;
import ai.mindconnect.llm.management.port.out.LlmConfigRepository;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.vectorstore.plugin.VectorStorePlugin;
import ai.mindconnect.vectorstore.port.in.VectorStoreService;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;

/** A store deleted is told to the grant follower, so that the grants on its name go with it. */
class DeletedStoreAccessTest {

    @Test
    void deleting_a_store_tells_the_grant_follower() {
        List<AccessResource> deleted = new CopyOnWriteArrayList<>();
        DefaultPluginRegistry registry = new DefaultPluginRegistry();
        registry.provide(ScopeSupplier.class, ScopeSupplier::local);
        registry.provide(LlmEmbeddingGateway.class, FakeEmbeddings::gateway);
        registry.provide(LlmConfigRepository.class, () -> FakeEmbeddings.configs(() -> { }));
        registry.provide(AccessGuard.class, () -> new AccessGuard() {
            @Override
            public boolean allows(AccessAction action, AccessResource what) {
                return true;
            }

            @Override
            public boolean allows(UserId user, AccessAction action, AccessResource what) {
                return true;
            }

            @Override
            public void require(AccessAction action, AccessResource what) {
            }
        });
        registry.provide(AccessGrantFollower.class, () -> new AccessGrantFollower() {
            @Override
            public void onRenamed(AccessResource from, AccessResource to) {
            }

            @Override
            public void onDeleted(AccessResource what) {
                deleted.add(what);
            }
        });
        registry.add(new VectorStorePlugin());
        AccessCheck.install(registry);
        VectorStoreService stores = registry.get(VectorStoreService.class);
        stores.get("docs");

        stores.deleteDefinition("docs");

        assertThat(deleted).containsExactly(AccessResource.VectorStore.of("docs"));
    }
}
