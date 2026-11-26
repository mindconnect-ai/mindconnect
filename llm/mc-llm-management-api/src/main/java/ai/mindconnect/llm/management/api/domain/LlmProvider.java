package ai.mindconnect.llm.management.api.domain;

import java.util.Arrays;
import java.util.List;
import java.util.Set;

/**
 * Who serves a model: what a config names as its provider, and what the
 * provider gives a config that says nothing itself — where its API lives, what
 * its models read and do, which additional parameters its gateway understands.
 * Ours are the constants of {@link StandardLlmProvider}; a provider of one's own
 * implements this with an {@link #id()} of its own and registers its gateway
 * under it.
 */
public interface LlmProvider {

    /** What a stored config holds as its provider, and what its gateway is found by. */
    String id();

    /** The provider as a person picks it from a list. */
    String label();

    /**
     * Where the provider's API lives, without the {@code /v1/…} path the gateways
     * append; {@code null} when it cannot be guessed, as for a customer's own resource.
     */
    String defaultBaseUrl();

    /** What a config of this provider reads and does when it declares nothing itself. */
    Set<LlmCapability> defaultCapabilities();

    /** The additional-parameter fields this provider's gateway understands. */
    List<AdditionalParamSpec> additionalParams();

    /** {@code baseUrl} if it holds anything, else this provider's {@link #defaultBaseUrl()}. */
    default String baseUrlOr(String baseUrl) {
        return baseUrl != null && !baseUrl.isBlank() ? baseUrl.trim() : defaultBaseUrl();
    }

    /** The specs that apply to a config of the given type. */
    default List<AdditionalParamSpec> additionalParams(LlmConfigType type) {
        return additionalParams().stream().filter(spec -> spec.appliesTo(type)).toList();
    }

    /**
     * The provider a stored config names: one of ours by its id, else a provider
     * known only by that id — its gateway is still found, its defaults are empty.
     */
    static LlmProvider of(String id) {
        return Arrays.stream(StandardLlmProvider.values())
                .filter(provider -> provider.id().equals(id))
                .<LlmProvider>map(provider -> provider)
                .findFirst()
                .orElseGet(() -> new NamedLlmProvider(id));
    }
}
