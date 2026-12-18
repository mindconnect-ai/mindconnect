package ai.mindconnect.vectorstore.adapter.memory;

import ai.mindconnect.agent.scope.NamespaceMap;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.vectorstore.domain.VectorStoreDefinition;
import ai.mindconnect.vectorstore.port.out.VectorStoreDefinitionRepository;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentSkipListMap;

/** The store definitions of each namespace on the heap, by the key of their name; gone with the process. */
public final class InMemoryVectorStoreDefinitionRepository implements VectorStoreDefinitionRepository {

    private final NamespaceMap<Map<String, VectorStoreDefinition>> byNamespace =
            new NamespaceMap<>(ConcurrentSkipListMap::new);
    private final ScopeSupplier scope;

    public InMemoryVectorStoreDefinitionRepository(ScopeSupplier scope) {
        this.scope = scope;
    }

    @Override
    public List<VectorStoreDefinition> findAll() {
        return List.copyOf(definitions().values());
    }

    @Override
    public Optional<VectorStoreDefinition> findById(String name) {
        return Optional.ofNullable(definitions().get(VectorStoreDefinition.keyOf(name)));
    }

    @Override
    public void save(VectorStoreDefinition definition) {
        definitions().put(definition.key(), definition);
    }

    @Override
    public VectorStoreDefinition saveIfAbsent(VectorStoreDefinition definition) {
        return definitions().computeIfAbsent(definition.key(), key -> definition);
    }

    @Override
    public void deleteById(String name) {
        definitions().remove(VectorStoreDefinition.keyOf(name));
    }

    private Map<String, VectorStoreDefinition> definitions() {
        return byNamespace.of(scope.namespace());
    }
}
