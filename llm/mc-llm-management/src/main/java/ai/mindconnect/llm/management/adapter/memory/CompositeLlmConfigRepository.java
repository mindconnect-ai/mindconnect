package ai.mindconnect.llm.management.adapter.memory;

import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.LlmConfigId;
import ai.mindconnect.llm.management.port.out.LlmConfigRepository;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * The stored LLM configs and read-only ones as one repository: what the gateway, the services and the
 * screens read. A name is looked up in the store first, so a stored config takes the place of a
 * read-only one of the same name — a change made in a screen is not undone by a configuration file
 * at the next start — and an alias in one source may point at a config in the other. Every write goes
 * to the store; a config of the read-only source is neither changed nor deleted, since the next start
 * would bring it back as it was. Nothing of the read-only source is ever written to the store.
 */
public final class CompositeLlmConfigRepository implements LlmConfigRepository {

    private final LlmConfigRepository stored;
    private final LlmConfigRepository readOnly;

    public CompositeLlmConfigRepository(LlmConfigRepository stored, LlmConfigRepository readOnly) {
        this.stored = stored;
        this.readOnly = readOnly;
    }

    /**
     * Saves to the store. A new config may carry the name of a read-only one and then takes its place.
     *
     * @throws UnsupportedOperationException when {@code config} is one of the read-only source, by its id
     */
    @Override
    public void save(LlmConfig config) {
        refuseReadOnly(config.id());
        stored.save(config);
    }

    /** The stored config of the id, else the read-only one, unless a stored config has taken its name. */
    @Override
    public Optional<LlmConfig> findById(LlmConfigId id) {
        return stored.findById(id).or(() -> readOnly.findById(id).filter(this::notShadowed));
    }

    @Override
    public Optional<LlmConfig> findByName(String name) {
        return stored.findByName(name).or(() -> readOnly.findByName(name));
    }

    /** The stored configs, then each read-only one whose name no stored config carries. */
    @Override
    public List<LlmConfig> findAll() {
        List<LlmConfig> all = new ArrayList<>(stored.findAll());
        Set<String> names = all.stream().map(LlmConfig::name).collect(Collectors.toSet());
        readOnly.findAll().stream().filter(config -> !names.contains(config.name())).forEach(all::add);
        all.sort(LlmConfig.BY_NAME);
        return all;
    }

    /** @throws UnsupportedOperationException when {@code id} is a config of the read-only source */
    @Override
    public void deleteById(LlmConfigId id) {
        refuseReadOnly(id);
        stored.deleteById(id);
    }

    private boolean notShadowed(LlmConfig config) {
        return stored.findByName(config.name()).isEmpty();
    }

    private void refuseReadOnly(LlmConfigId id) {
        readOnly.findById(id).ifPresent(config -> {
            throw new UnsupportedOperationException("LLM config '" + config.name() + "' is read-only: it comes "
                    + "from the application's configuration, not from the store. Change it there, or create a "
                    + "config of the same name, which takes its place.");
        });
    }
}
