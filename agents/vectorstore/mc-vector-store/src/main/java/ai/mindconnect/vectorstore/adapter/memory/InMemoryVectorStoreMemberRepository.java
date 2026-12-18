package ai.mindconnect.vectorstore.adapter.memory;

import ai.mindconnect.agent.scope.NamespaceMap;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.vectorstore.domain.EntityRef;
import ai.mindconnect.vectorstore.domain.VectorStoreDefinition;
import ai.mindconnect.vectorstore.port.out.VectorStoreMemberRepository;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentSkipListMap;

/** Which entities each store of each namespace lists, on the heap, in the order they were added. */
public final class InMemoryVectorStoreMemberRepository implements VectorStoreMemberRepository {

    private final NamespaceMap<Map<String, Set<EntityRef>>> byNamespace =
            new NamespaceMap<>(ConcurrentSkipListMap::new);
    private final ScopeSupplier scope;

    public InMemoryVectorStoreMemberRepository(ScopeSupplier scope) {
        this.scope = scope;
    }

    @Override
    public List<EntityRef> findAll(String store) {
        Set<EntityRef> members = stores().get(VectorStoreDefinition.keyOf(store));
        if (members == null) {
            return List.of();
        }
        synchronized (members) {
            return List.copyOf(members);
        }
    }

    @Override
    public List<String> findStores(EntityRef member) {
        return stores().entrySet().stream().filter(store -> {
            synchronized (store.getValue()) {
                return store.getValue().contains(member);
            }
        }).map(Map.Entry::getKey).toList();
    }

    @Override
    public void save(String store, EntityRef member) {
        Set<EntityRef> members = stores().computeIfAbsent(VectorStoreDefinition.keyOf(store),
                key -> new LinkedHashSet<>());
        synchronized (members) {
            members.add(member);
        }
    }

    @Override
    public void delete(String store, EntityRef member) {
        Set<EntityRef> members = stores().get(VectorStoreDefinition.keyOf(store));
        if (members != null) {
            synchronized (members) {
                members.remove(member);
            }
        }
    }

    @Override
    public void deleteAll(String store) {
        stores().remove(VectorStoreDefinition.keyOf(store));
    }

    private Map<String, Set<EntityRef>> stores() {
        return byNamespace.of(scope.namespace());
    }
}
