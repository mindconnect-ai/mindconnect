package ai.mindconnect.llm.model.standard;

import ai.mindconnect.llm.model.api.domain.LlmModelProviderId;

/**
 * The providers our models serve, by the id a stored config names them with. The
 * same names as the management API's {@code StandardLlmModelProvider}, which
 * describes them for a person; here they are only what a model is registered and
 * bound under, so the models need nothing of the management API. A gateway test
 * holds the two lists together.
 */
public enum StandardLlmModelProviderId {
    LM_STUDIO, OPENAI, OPENAI_CHAT_COMPLETIONS, AZURE_OPENAI, GROQ, ANTHROPIC, OLLAMA, MISTRAL, DEEPSEEK,
    TOGETHER, OPENROUTER, PERPLEXITY, FIREWORKS, XAI, MOONSHOT, GOOGLE_GEMINI;

    /** The id as the model API carries it. */
    public LlmModelProviderId id() {
        return new LlmModelProviderId(name());
    }
}
