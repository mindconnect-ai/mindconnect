package ai.mindconnect.llm.management.adapter.memory;

import ai.mindconnect.scope.TenantScope;
import ai.mindconnect.common.Versions;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.LlmConfigId;
import ai.mindconnect.llm.management.port.out.LlmConfigRepository;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/** In-memory {@link LlmConfigRepository} — process-lifetime storage, no persistence. */
public class InMemoryLlmConfigRepository implements LlmConfigRepository {

    private final TenantScope scope;
    private final Map<String, Map<LlmConfigId, LlmConfig>> store;

    public InMemoryLlmConfigRepository(TenantScope scope) {
        this.scope = scope;
        this.store = new ConcurrentHashMap<>();
    }

    /** A store for a program of its own, the {@code local} namespace, holding these configs. */
    public static InMemoryLlmConfigRepository of(LlmConfig... configs) {
        InMemoryLlmConfigRepository repository = new InMemoryLlmConfigRepository(TenantScope.local());
        for (LlmConfig config : configs) {
            repository.save(config);
        }
        return repository;
    }

    @Override
    public void save(LlmConfig config) {
        namespace().compute(config.id(), (id, current) -> config.withVersion(Versions.next(
                current == null ? null : current.version(), config.version(), "LlmConfig", id.value())));
    }

    @Override
    public Optional<LlmConfig> findById(LlmConfigId id) {
        return Optional.ofNullable(namespace().get(id));
    }

    @Override
    public Optional<LlmConfig> findByName(String name) {
        return namespace().values().stream()
                .filter(c -> c.name().equals(name))
                .findFirst();
    }

    @Override
    public List<LlmConfig> findAll() {
        return namespace().values().stream().sorted(LlmConfig.BY_NAME).toList();
    }

    @Override
    public void deleteById(LlmConfigId id) {
        namespace().remove(id);
    }

    /** The entries of the namespace the scope names now, empty the first time it asks. */
    private Map<LlmConfigId, LlmConfig> namespace() {
        return store.computeIfAbsent(scope.tenant().namespace(), namespace -> new ConcurrentHashMap<>());
    }
}
