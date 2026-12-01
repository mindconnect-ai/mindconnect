package ai.mindconnect.llm.model.standard;

import ai.mindconnect.llm.model.domain.LlmModelProviderId;

/**
 * The providers our models serve, by the id a stored config names them with: the
 * names of the management API's {@code StandardLlmModelProvider}, kept apart so the
 * models need nothing of it.
 */
public enum StandardLlmModelProviderId {
    LM_STUDIO, OPENAI, OPENAI_CHAT_COMPLETIONS, AZURE_OPENAI, GROQ, ANTHROPIC, OLLAMA, MISTRAL, DEEPSEEK,
    TOGETHER, OPENROUTER, PERPLEXITY, FIREWORKS, XAI, MOONSHOT, GOOGLE_GEMINI;

    public LlmModelProviderId id() {
        return new LlmModelProviderId(name());
    }
}
