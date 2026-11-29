package ai.mindconnect.llm.management.api.domain;

import java.util.List;
import java.util.Set;

/**
 * A provider known only by its id: what a stored config names when the provider
 * is none of ours. Its chat model is found by the id; it has no defaults, so a config
 * of it declares its base URL and capabilities itself.
 */
public record NamedLlmModelProvider(String id) implements LlmModelProvider {

    @Override
    public String label() {
        return id;
    }

    @Override
    public String defaultBaseUrl() {
        return null;
    }

    @Override
    public Set<LlmCapability> defaultCapabilities() {
        return Set.of();
    }

    @Override
    public List<AdditionalParamSpec> additionalParams() {
        return List.of();
    }
}
