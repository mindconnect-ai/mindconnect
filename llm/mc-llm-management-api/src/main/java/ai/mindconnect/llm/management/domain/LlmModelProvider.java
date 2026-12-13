package ai.mindconnect.llm.management.domain;

import ai.mindconnect.llm.model.domain.LlmModelProviderId;

import java.util.Arrays;
import java.util.List;
import java.util.Set;

/**
 * Who serves a model, as the admin form and a config see it: what a config names as its
 * provider, and what the provider gives a config that says nothing itself — where its API lives, what
 * its models read and do, which additional parameters its chat model understands.
 * Ours are the constants of {@link StandardLlmModelProvider}; a provider of one's own
 * implements this with an {@link #id()} of its own and registers its chat model
 * under it.
 */
public interface LlmModelProvider {

    /** What a stored config holds as its provider, and what its chat model is found by. */
    String id();

    /**
     * The provider's identity as the model API carries it: what a model bundle keys its chat
     * models by. The description here stays with the management API; only the identity goes down.
     */
    default LlmModelProviderId providerId() {
        return new LlmModelProviderId(id());
    }

    /** The provider as a person picks it from a list. */
    String label();

    /**
     * Where the provider's API lives, without the {@code /v1/…} path the chat models
     * append; {@code null} when it cannot be guessed, as for a customer's own resource.
     */
    String defaultBaseUrl();

    /** What a config of this provider reads and does when it declares nothing itself. */
    Set<LlmCapability> defaultCapabilities();

    /** The additional-parameter fields this provider's chat model understands. */
    List<AdditionalParamSpec> additionalParams();

    /**
     * Whether a config of this type can be served by this provider at all: the admin form offers the
     * provider only for those. Every type unless a provider says otherwise.
     */
    default boolean serves(LlmConfigType type) {
        return true;
    }

    /** The output-token cap a chat config of this provider gets from {@link LlmConfig#of} when it sets none. */
    default int defaultMaxOutputTokens() {
        return 4096;
    }

    /**
     * The context window a chat config of this provider gets from {@link LlmConfig#of} when it
     * sets none; {@code null} means unknown, as for a provider whose models differ too much to guess.
     */
    default Integer defaultContextWindowTokens() {
        return null;
    }

    /**
     * The key a config of this provider gets from {@link LlmConfig#of} when it sets none: a
     * fixed stand-in for a local server that checks no key but whose client wants one; {@code null}
     * for a provider that needs a real key.
     */
    default String defaultApiKey() {
        return null;
    }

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
     * known only by that id — its chat model is still found, its defaults are empty.
     */
    static LlmModelProvider of(String id) {
        return Arrays.stream(StandardLlmModelProvider.values())
                .filter(provider -> provider.id().equals(id))
                .<LlmModelProvider>map(provider -> provider)
                .findFirst()
                .orElseGet(() -> new NamedLlmModelProvider(id));
    }
}
