package ai.mindconnect.agent.starter.session;

import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;

import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.port.in.AccessGuard;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.LlmConfigId;
import ai.mindconnect.llm.management.port.in.LlmConfigService;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * The LLM configs as the application's beans change them, a rename or a delete told to the installation's
 * {@link AccessGuard}, so that the grants on a config's name go with it — whether the admin UI or the REST
 * API saves. The LLM area knows no access, so the agents' side wraps the service where it hands it out; where
 * no guard is installed nothing is told.
 */
final class AccessFollowingLlmConfigService implements LlmConfigService {

    private final LlmConfigService llmConfigService;
    private final Supplier<Optional<AccessGuard>> guard;

    AccessFollowingLlmConfigService(LlmConfigService llmConfigService, Supplier<Optional<AccessGuard>> guard) {
        this.llmConfigService = llmConfigService;
        this.guard = guard;
    }

    /** {@code registry}'s service, telling the registry's guard, looked up at each write. */
    static LlmConfigService of(PluginRegistry registry) {
        return new AccessFollowingLlmConfigService(registry.get(LlmConfigService.class),
                () -> registry.find(AccessGuard.class));
    }

    @Override
    public List<LlmConfig> getConfigs() {
        return llmConfigService.getConfigs();
    }

    @Override
    public Optional<LlmConfig> findConfig(LlmConfigId id) {
        return llmConfigService.findConfig(id);
    }

    @Override
    public Optional<LlmConfig> findConfig(String name) {
        return llmConfigService.findConfig(name);
    }

    @Override
    public Optional<LlmConfig> findResolvedConfig(String name) {
        return llmConfigService.findResolvedConfig(name);
    }

    @Override
    public LlmConfig save(LlmConfig config) {
        Optional<LlmConfig> before = config.id() == null ? Optional.empty() : llmConfigService.findConfig(config.id());
        LlmConfig saved = llmConfigService.save(config);
        before.ifPresent(stored -> guard.get().ifPresent(found ->
                found.renamed(AccessResource.LlmConfig.of(stored.name()), AccessResource.LlmConfig.of(saved.name()))));
        return saved;
    }

    @Override
    public boolean delete(LlmConfigId id) {
        Optional<LlmConfig> before = llmConfigService.findConfig(id);
        boolean deleted = llmConfigService.delete(id);
        if (deleted) {
            before.ifPresent(gone -> guard.get().ifPresent(found ->
                    found.deleted(AccessResource.LlmConfig.of(gone.name()))));
        }
        return deleted;
    }
}
