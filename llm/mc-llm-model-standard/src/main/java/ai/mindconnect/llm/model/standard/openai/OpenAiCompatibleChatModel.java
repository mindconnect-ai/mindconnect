package ai.mindconnect.llm.model.standard.openai;

import ai.mindconnect.llm.model.api.domain.LlmModelEndpoint;
import ai.mindconnect.llm.model.api.domain.LlmModelProviderId;
import com.fasterxml.jackson.databind.ObjectMapper;
import okhttp3.OkHttpClient;

/**
 * OpenAI-compatible chat-completions adapter (works with LM Studio, Ollama,
 * Groq, Mistral, vLLM, OpenAI itself, …). One instance per provider, since the
 * servers differ in what they accept beyond the common protocol.
 */
public class OpenAiCompatibleChatModel extends AbstractOpenAiChatModel {

    /** @param provider the provider this model speaks for; it decides the server's quirks */
    public OpenAiCompatibleChatModel(OkHttpClient httpClient, ObjectMapper objectMapper, LlmModelProviderId provider) {
        super(httpClient, objectMapper, provider);
    }

    @Override
    protected String endpointUrl(LlmModelEndpoint endpoint, String model) {
        return endpoint.baseUrl() + "/v1/chat/completions";
    }

    @Override
    protected String authHeader(LlmModelEndpoint endpoint) {
        return "Bearer " + endpoint.apiKey();
    }
}
