package ai.mindconnect.agent.starter.session;

import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.function.Supplier;

import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessDeniedException;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.port.in.AccessGrantFollower;
import ai.mindconnect.agent.access.port.in.AccessGuard;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.LlmConfigId;
import ai.mindconnect.llm.management.port.in.LlmConfigService;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * The LLM configs as whoever the current work runs for may see and write them — whether the admin UI or the
 * REST API asks. A config one may not {@link AccessAction#READ read} is not there: not listed, not found, not
 * resolved, none to change or delete. Saving and deleting a config needs {@link AccessAction#MANAGE} on it,
 * asked of the installation's {@link AccessGuard}, a rename under the stored and under the new name, and
 * refuses with {@link AccessDeniedException} otherwise. A rename or a delete is told to the
 * {@link AccessGrantFollower} afterwards, so that the grants on the config's name go with it. The LLM area
 * knows no access, so the agents' side wraps the service where it hands it out; where no guard is installed
 * nothing is checked, and where no follower is, nothing is told. The runtime resolves a turn's model through
 * the registry's own service, which this does not wrap: whether a session may use its model is asked once,
 * where the session opens or switches its agent.
 */
public final class AccessCheckedLlmConfigService implements LlmConfigService {

    private final LlmConfigService llmConfigService;
    private final Supplier<Optional<AccessGuard>> guard;
    private final Supplier<Optional<AccessGrantFollower>> follower;

    public AccessCheckedLlmConfigService(LlmConfigService llmConfigService, Supplier<Optional<AccessGuard>> guard,
                                  Supplier<Optional<AccessGrantFollower>> follower) {
        this.llmConfigService = llmConfigService;
        this.guard = guard;
        this.follower = follower;
    }

    /** {@code registry}'s service, asking the registry's guard and telling its follower, looked up at each write. */
    public static LlmConfigService of(PluginRegistry registry) {
        return new AccessCheckedLlmConfigService(registry.get(LlmConfigService.class),
                () -> registry.find(AccessGuard.class), () -> registry.find(AccessGrantFollower.class));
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
        Optional<LlmConfig> before = config.id() == null ? Optional.empty() : readable(config.id());
        before.ifPresent(this::manage);
        manage(config);
        LlmConfig saved = llmConfigService.save(config);
        before.ifPresent(stored -> follower.get().ifPresent(found ->
                found.renamed(resource(stored), resource(saved))));
        return saved;
    }

    /** A config one may not read is not deleted, as one that does not exist. */
    @Override
    public boolean delete(LlmConfigId id) {
        Optional<LlmConfig> before = llmConfigService.findConfig(id).filter(this::reads);
        if (before.isEmpty()) {
            return false;
        }
        manage(before.get());
        boolean deleted = llmConfigService.delete(id);
        if (deleted) {
            follower.get().ifPresent(found -> found.deleted(resource(before.get())));
        }
        return deleted;
    }

    private Optional<LlmConfig> readable(LlmConfigId id) {
        Optional<LlmConfig> found = llmConfigService.findConfig(id);
        if (found.isPresent() && !reads(found.get())) {
            throw new NoSuchElementException("There is no LLM config " + id.value());
        }
        return found;
    }

    private boolean reads(LlmConfig config) {
        return reads(config.name());
    }

    private boolean reads(String name) {
        return guard.get().map(found -> found.allows(AccessAction.READ, AccessResource.LlmConfig.of(name)))
                .orElse(true);
    }

    private void manage(LlmConfig config) {
        guard.get().ifPresent(found -> found.require(AccessAction.MANAGE, resource(config)));
    }

    private static AccessResource.LlmConfig resource(LlmConfig config) {
        return AccessResource.LlmConfig.of(config.name());
    }
}
