package ai.mindconnect.agent.registry.adapter.memory;

import ai.mindconnect.agent.registry.domain.RegistrySource;
import ai.mindconnect.agent.registry.domain.RegistrySourceId;
import ai.mindconnect.agent.registry.port.out.RegistrySourceRepository;
import ai.mindconnect.agent.scope.NamespaceMap;
import ai.mindconnect.agent.scope.ScopeSupplier;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The registries of a process that keeps nothing — tests, and an embedded runtime. Each namespace
 * has its own, as on files and in Postgres: a source names a token variable of the process, so one
 * namespace must not see or edit another's.
 */
public class InMemoryRegistrySourceRepository implements RegistrySourceRepository {

    private final ScopeSupplier scope;
    private final NamespaceMap<Map<RegistrySourceId, RegistrySource>> sources = new NamespaceMap<>(ConcurrentHashMap::new);

    public InMemoryRegistrySourceRepository(ScopeSupplier scope) {
        this.scope = scope;
    }

    private Map<RegistrySourceId, RegistrySource> sources() {
        return sources.of(scope.namespace());
    }

    @Override
    public RegistrySource save(RegistrySource source) {
        sources().put(source.id(), source);
        return source;
    }

    @Override
    public Optional<RegistrySource> findById(RegistrySourceId id) {
        return Optional.ofNullable(sources().get(id));
    }

    @Override
    public List<RegistrySource> findAll() {
        return sources().values().stream()
                .sorted(Comparator.comparing(RegistrySource::name, String.CASE_INSENSITIVE_ORDER))
                .toList();
    }

    @Override
    public void deleteById(RegistrySourceId id) {
        sources().remove(id);
    }
}
