package ai.mindconnect.vectorstore.adapter.memory;

import ai.mindconnect.agent.scope.NamespaceMap;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.common.Versions;
import ai.mindconnect.vectorstore.domain.VectorStoreDefinition;
import ai.mindconnect.vectorstore.domain.VectorStoreTemplate;
import ai.mindconnect.vectorstore.port.out.VectorStoreTemplateRepository;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentSkipListMap;

/** The templates of each namespace on the heap, by the key of their name; gone with the process. */
public final class InMemoryVectorStoreTemplateRepository implements VectorStoreTemplateRepository {

    private final NamespaceMap<Map<String, VectorStoreTemplate>> byNamespace =
            new NamespaceMap<>(ConcurrentSkipListMap::new);
    private final ScopeSupplier scope;

    public InMemoryVectorStoreTemplateRepository(ScopeSupplier scope) {
        this.scope = scope;
    }

    @Override
    public List<VectorStoreTemplate> findAll() {
        return List.copyOf(templates().values());
    }

    @Override
    public Optional<VectorStoreTemplate> findById(String name) {
        return Optional.ofNullable(templates().get(VectorStoreDefinition.keyOf(name)));
    }

    @Override
    public VectorStoreTemplate save(VectorStoreTemplate template) {
        return templates().compute(VectorStoreDefinition.keyOf(template.name()), (key, stored) ->
                template.withVersion(Versions.next(stored == null ? null : stored.version().orElse(null),
                        template.version().orElse(null), "VectorStoreTemplate", template.name())));
    }

    @Override
    public void deleteById(String name) {
        templates().remove(VectorStoreDefinition.keyOf(name));
    }

    private Map<String, VectorStoreTemplate> templates() {
        return byNamespace.of(scope.namespace());
    }
}
