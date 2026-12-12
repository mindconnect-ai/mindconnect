package ai.mindconnect.namespace.access.check;

import java.util.List;
import java.util.Optional;

import ai.mindconnect.agent.access.domain.AccessDeniedException;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.port.in.AccessGrantFollower;
import ai.mindconnect.agent.access.port.in.AccessGuard;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.LlmConfigId;
import ai.mindconnect.llm.management.port.out.LlmConfigRepository;

/**
 * The stored LLM configs as the registry hands them out, to its {@code LlmConfigService} and to everybody else:
 * saving and deleting one needs {@link AccessAction#MANAGE} on it, as whoever the current work runs for, and is
 * refused with {@link AccessDeniedException} otherwise; the system, which seeding and start-up run as, may. A
 * rename or a delete is told to the {@link AccessGrantFollower}, so that the grants on the config's name go with it.
 * Reading is not checked: a config's grant restricts choosing it as a model, which the sessions ask. The LLM
 * area knows no access, so the access plugin decorates the registry's store with this one ({@link AccessCheck});
 * each write goes through a {@link DefinitionWrite}, which also reports it to the audit.
 */
public final class AccessCheckedLlmConfigRepository implements LlmConfigRepository {

    private final LlmConfigRepository llmConfigRepository;
    private final DefinitionWrite write;

    public AccessCheckedLlmConfigRepository(LlmConfigRepository llmConfigRepository, AccessGuard guard,
                                            AccessGrantFollower follower) {
        this.llmConfigRepository = llmConfigRepository;
        this.write = new DefinitionWrite(guard, follower);
    }

    @Override
    public void save(LlmConfig config) {
        write.save(stored(config.id()), AccessResource.LlmConfig.of(config.name()), () -> llmConfigRepository.save(config));
    }

    @Override
    public Optional<LlmConfig> findById(LlmConfigId id) {
        return llmConfigRepository.findById(id);
    }

    @Override
    public Optional<LlmConfig> findByName(String name) {
        return llmConfigRepository.findByName(name);
    }

    @Override
    public List<LlmConfig> findAll() {
        return llmConfigRepository.findAll();
    }

    @Override
    public void deleteById(LlmConfigId id) {
        write.delete(stored(id), () -> llmConfigRepository.deleteById(id));
    }

    @Override
    public Optional<LlmConfig> findResolvedByName(String name) {
        return llmConfigRepository.findResolvedByName(name);
    }

    private Optional<AccessResource.LlmConfig> stored(LlmConfigId id) {
        return id == null ? Optional.empty()
                : llmConfigRepository.findById(id).map(stored -> AccessResource.LlmConfig.of(stored.name()));
    }
}
