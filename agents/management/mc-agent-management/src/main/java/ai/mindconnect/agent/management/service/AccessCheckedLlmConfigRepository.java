package ai.mindconnect.agent.management.service;

import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;

import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessDeniedException;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.port.in.AccessGuard;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.LlmConfigId;
import ai.mindconnect.llm.management.port.out.LlmConfigRepository;

/**
 * The stored LLM configs as the registry hands them out, to its {@code LlmConfigService} and to everybody else:
 * saving and deleting one needs {@link AccessAction#MANAGE} on it, as whoever the current work runs for, and is
 * refused with {@link AccessDeniedException} otherwise; the system, which seeding and start-up run as, may. A
 * rename or a delete is told to the {@link AccessGuard}, so that the grants on the config's name go with it.
 * Reading is not checked: a config's grant restricts choosing it as a model, which the sessions ask. The LLM
 * area knows no access, so the registry's store is decorated with this one ({@link CheckedManagement}); where
 * no guard is installed nothing is checked or told.
 */
public final class AccessCheckedLlmConfigRepository implements LlmConfigRepository {

    private final LlmConfigRepository llmConfigRepository;
    private final Supplier<Optional<AccessGuard>> guard;

    public AccessCheckedLlmConfigRepository(LlmConfigRepository llmConfigRepository,
                                            Supplier<Optional<AccessGuard>> guard) {
        this.llmConfigRepository = llmConfigRepository;
        this.guard = guard;
    }

    /** A stored config may be changed by who may manage it as stored, a new one by who may manage it as given. */
    @Override
    public void save(LlmConfig config) {
        Optional<LlmConfig> before = config.id() == null ? Optional.empty() : llmConfigRepository.findById(config.id());
        manage(guard, before.orElse(config).name());
        llmConfigRepository.save(config);
        before.ifPresent(stored -> guard.get().ifPresent(found ->
                found.renamed(AccessResource.LlmConfig.of(stored.name()), AccessResource.LlmConfig.of(config.name()))));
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
        Optional<LlmConfig> before = llmConfigRepository.findById(id);
        before.ifPresent(stored -> manage(guard, stored.name()));
        llmConfigRepository.deleteById(id);
        before.ifPresent(gone -> guard.get().ifPresent(found -> found.deleted(AccessResource.LlmConfig.of(gone.name()))));
    }

    @Override
    public Optional<LlmConfig> findResolvedByName(String name) {
        return llmConfigRepository.findResolvedByName(name);
    }

    /** @throws AccessDeniedException unless whoever the work runs for may manage the config of that name */
    static void manage(Supplier<Optional<AccessGuard>> guard, String configName) {
        guard.get().ifPresent(found -> found.require(AccessAction.MANAGE, AccessResource.LlmConfig.of(configName)));
    }
}
