package ai.mindconnect.llm.model.api.domain;

/**
 * Which provider a chat model speaks for, by the id a stored config holds as its
 * provider ({@code "ANTHROPIC"}, {@code "OPENAI"} or one's own). Only the identity
 * lives here: a model bundle names the providers it serves without knowing how an
 * admin form describes them, and the gateway finds a config's model by it.
 */
public record LlmModelProviderId(String value) {

    public LlmModelProviderId {
        if (value == null || value.isBlank()) throw new IllegalArgumentException("provider id must not be blank");
    }

    @Override
    public String toString() {
        return value;
    }
}
