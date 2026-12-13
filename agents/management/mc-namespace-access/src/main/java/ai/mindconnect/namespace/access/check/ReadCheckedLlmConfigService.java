package ai.mindconnect.namespace.access.check;

import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.function.Supplier;

import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.port.in.AccessGuard;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.LlmConfigId;
import ai.mindconnect.llm.management.port.in.LlmConfigService;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * The LLM configs as whoever the current work runs for may see them — as a host hands the service out to its
 * doors, the admin UI and the REST API. A config one may not {@link AccessAction#READ read} is not there: not
 * listed, not found, not resolved, none to change or delete. Writing is asked where the access plugin decorates
 * the registry's store ({@link AccessCheckedLlmConfigRepository}). The runtime resolves a turn's model through
 * the registry's own service, which this does not wrap: whether a session may use its model is asked once,
 * where the session opens or switches its agent. Where no guard is installed nothing is checked.
 */
public final class ReadCheckedLlmConfigService implements LlmConfigService {

    private final LlmConfigService llmConfigService;
    private final Supplier<Optional<AccessGuard>> guard;

    public ReadCheckedLlmConfigService(LlmConfigService llmConfigService, Supplier<Optional<AccessGuard>> guard) {
        this.llmConfigService = llmConfigService;
        this.guard = guard;
    }

    /** {@code registry}'s service, asking the registry's guard, looked up at each call. */
    public static LlmConfigService of(PluginRegistry registry) {
        return new ReadCheckedLlmConfigService(registry.get(LlmConfigService.class),
                () -> registry.find(AccessGuard.class));
    }

    @Override
    public List<LlmConfig> getConfigs() {
        return llmConfigService.getConfigs().stream().filter(this::reads).toList();
    }

    @Override
    public Optional<LlmConfig> findConfig(LlmConfigId id) {
        return llmConfigService.findConfig(id).filter(this::reads);
    }

    @Override
    public Optional<LlmConfig> findConfig(String name) {
        return llmConfigService.findConfig(name).filter(this::reads);
    }

    /**
     * The config of {@code name}, aliases followed, where one may read both the config of that name and the
     * one it resolves to: an alias one may read shows no config one may not.
     */
    @Override
    public Optional<LlmConfig> findResolvedConfig(String name) {
        return reads(name) ? llmConfigService.findResolvedConfig(name).filter(this::reads) : Optional.empty();
    }

    /** @throws NoSuchElementException for a stored config one may not read, as there were none */
    @Override
    public LlmConfig save(LlmConfig config) {
        if (config.id() != null) {
            llmConfigService.findConfig(config.id()).filter(stored -> !reads(stored)).ifPresent(stored -> {
                throw new NoSuchElementException("There is no LLM config " + config.id().value());
            });
        }
        return llmConfigService.save(config);
    }

    /** A config one may not read is not deleted, as one that does not exist. */
    @Override
    public boolean delete(LlmConfigId id) {
        return findConfig(id).isPresent() && llmConfigService.delete(id);
    }

    private boolean reads(LlmConfig config) {
        return reads(config.name());
    }

    private boolean reads(String name) {
        return guard.get().map(found -> found.allows(AccessAction.READ, AccessResource.LlmConfig.of(name)))
                .orElse(true);
    }
}
