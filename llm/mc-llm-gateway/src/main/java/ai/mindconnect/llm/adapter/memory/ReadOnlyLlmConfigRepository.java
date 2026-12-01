package ai.mindconnect.llm.adapter.memory;

import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.LlmConfigId;
import ai.mindconnect.llm.management.port.out.LlmConfigRepository;

import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * LLM configs that are given, not kept: a fixed list, the same in every namespace, read like a store
 * and never written — the configs an application states in its configuration file, say. Beside a
 * store it is the second source of a {@code CompositeLlmConfigRepository}; where the registry holds one,
 * {@code LlmRepositoryPlugin} combines it with the stored configs.
 */
public final class ReadOnlyLlmConfigRepository implements LlmConfigRepository {

    private final List<LlmConfig> configs;

    /** @throws IllegalArgumentException when two configs carry one name or one id */
    public ReadOnlyLlmConfigRepository(List<LlmConfig> configs) {
        Set<String> names = new HashSet<>();
        Set<LlmConfigId> ids = new HashSet<>();
        for (LlmConfig config : configs) {
            if (!names.add(config.name()) || !ids.add(config.id())) {
                throw new IllegalArgumentException("Two LLM configs carry the name '" + config.name() + "' or its id");
            }
        }
        this.configs = List.copyOf(configs);
    }

    /** @throws UnsupportedOperationException always: nothing here is written */
    @Override
    public void save(LlmConfig config) {
        throw new UnsupportedOperationException("LLM config '" + config.name() + "' cannot be saved: "
                + "this repository holds a fixed list of configs");
    }

    @Override
    public Optional<LlmConfig> findById(LlmConfigId id) {
        return configs.stream().filter(config -> config.id().equals(id)).findFirst();
    }

    @Override
    public Optional<LlmConfig> findByName(String name) {
        return configs.stream().filter(config -> config.name().equals(name)).findFirst();
    }

    /** Every config, in the order given. */
    @Override
    public List<LlmConfig> findAll() {
        return configs;
    }

    /** @throws UnsupportedOperationException always: nothing here is deleted */
    @Override
    public void deleteById(LlmConfigId id) {
        throw new UnsupportedOperationException("LLM config " + id + " cannot be deleted: "
                + "this repository holds a fixed list of configs");
    }
}
