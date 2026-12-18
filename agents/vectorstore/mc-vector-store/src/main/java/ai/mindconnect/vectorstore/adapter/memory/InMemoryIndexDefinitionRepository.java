package ai.mindconnect.vectorstore.adapter.memory;

import ai.mindconnect.agent.scope.NamespaceMap;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.vectorstore.domain.IndexDefinition;
import ai.mindconnect.vectorstore.port.out.IndexDefinitionRepository;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentSkipListMap;

/** The index definitions each namespace saved, on the heap; gone with the process. */
public final class InMemoryIndexDefinitionRepository implements IndexDefinitionRepository {

    private final NamespaceMap<Map<String, IndexDefinition>> byNamespace =
            new NamespaceMap<>(ConcurrentSkipListMap::new);
    private final ScopeSupplier scope;

    public InMemoryIndexDefinitionRepository(ScopeSupplier scope) {
        this.scope = scope;
    }

    @Override
    public List<IndexDefinition> findAll() {
        return List.copyOf(indexes().values());
    }

    @Override
    public Optional<IndexDefinition> findById(String name) {
        return Optional.ofNullable(indexes().get(name));
    }

    @Override
    public void save(IndexDefinition index) {
        indexes().put(index.name(), index);
    }

    @Override
    public void deleteById(String name) {
        indexes().remove(name);
    }

    private Map<String, IndexDefinition> indexes() {
        return byNamespace.of(scope.namespace());
    }
}
