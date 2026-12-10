package ai.mindconnect.llm.management.port.out;

import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.LlmConfigId;

import java.util.List;
import java.util.Optional;

/**
 * Storage of LLM configurations. An adapter works in the namespace the scope
 * names per call; a config's name is unique within it.
 */
public interface LlmConfigRepository {

    void save(LlmConfig config);

    Optional<LlmConfig> findById(LlmConfigId id);

    Optional<LlmConfig> findByName(String name);

    /** Every config of the namespace, in the order of {@link LlmConfig#BY_NAME}. */
    List<LlmConfig> findAll();

    void deleteById(LlmConfigId id);

    /**
     * Like {@link #findByName(String)}, but follows an alias to the concrete
     * config behind it — what every caller that reads the model, the provider
     * or the context window needs, because an alias carries none of them.
     *
     * @throws IllegalStateException if the alias chain is broken, circular, or too deep
     */
    default Optional<LlmConfig> findResolvedByName(String name) {
        return findByName(name)
                .map(config -> config.resolveAlias(
                        target -> findByName(target).orElse(null)));
    }
}
