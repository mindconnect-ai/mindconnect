package ai.mindconnect.llm.model.standard.bundle;

import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.llm.model.api.domain.LlmModelProviderId;
import ai.mindconnect.llm.model.standard.StandardLlmModelProviderId;
import ai.mindconnect.llm.model.api.port.out.LlmEmbeddingModel;
import ai.mindconnect.llm.model.api.port.out.LlmChatModel;
import ai.mindconnect.llm.model.api.port.out.LlmModelBundle;
import ai.mindconnect.llm.model.api.port.out.LlmTranscriptionModel;
import ai.mindconnect.llm.model.standard.anthropic.ClaudeChatModel;
import ai.mindconnect.llm.model.standard.gemini.GeminiChatModel;
import ai.mindconnect.llm.model.standard.openai.AzureOpenAiChatModel;
import ai.mindconnect.llm.model.standard.openai.OpenAiCompatibleChatModel;
import ai.mindconnect.llm.model.standard.openai.OpenAiEmbeddingModel;
import ai.mindconnect.llm.model.standard.openai.OpenAiResponsesChatModel;
import ai.mindconnect.llm.model.standard.openai.OpenAiTranscriptionModel;
import com.fasterxml.jackson.databind.ObjectMapper;
import okhttp3.OkHttpClient;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

/**
 * Our models: a chat model per provider family, embedding and transcription, so that
 * whoever assembles a gateway does not pick the model class for each provider. All
 * share one HTTP client and one mapper: okhttp wants one client per program, for its connection pool
 * and its dispatcher threads.
 *
 * <p>{@link #close()} shuts the HTTP client down, so its threads do not keep a
 * finished program alive. Close only bundles that own their client, as those
 * from {@link #create()} do; a client shared with others is closed by its owner.
 */
public final class LlmStandardModelBundle implements LlmModelBundle {

    private final OkHttpClient http;
    private final ObjectMapper json;

    public LlmStandardModelBundle(OkHttpClient http, ObjectMapper json) {
        this.http = http;
        this.json = json;
    }

    /**
     * Our models on an HTTP client and a mapper of their own, for a program that has neither.
     * The read timeout is long: a model that thinks before it streams its first token is silent
     * for a while, and okhttp's default of ten seconds would cut it off.
     */
    public static LlmStandardModelBundle create() {
        OkHttpClient http = new OkHttpClient.Builder()
                .connectTimeout(30, TimeUnit.SECONDS)
                .readTimeout(120, TimeUnit.SECONDS)
                .writeTimeout(30, TimeUnit.SECONDS)
                .build();
        return new LlmStandardModelBundle(http, new JsonMapperFactory(List.of()).create());
    }

    /**
     * A chat model for every provider. A provider without its own protocol
     * speaks the OpenAI-compatible one; OpenAI itself speaks the Responses API,
     * the only one where tools and reasoning go together. Each compatible model is
     * bound to its provider, which decides the quirks of that server.
     */
    @Override
    public Map<LlmModelProviderId, LlmChatModel> chatModel() {
        Map<LlmModelProviderId, LlmChatModel> chatModelByProvider = new LinkedHashMap<>();
        for (StandardLlmModelProviderId provider : StandardLlmModelProviderId.values()) {
            chatModelByProvider.put(provider.id(), new OpenAiCompatibleChatModel(http, json, provider.id()));
        }
        chatModelByProvider.put(StandardLlmModelProviderId.OPENAI.id(), new OpenAiResponsesChatModel(http, json));
        chatModelByProvider.put(StandardLlmModelProviderId.ANTHROPIC.id(), new ClaudeChatModel(http, json));
        chatModelByProvider.put(StandardLlmModelProviderId.AZURE_OPENAI.id(), new AzureOpenAiChatModel(http, json));
        chatModelByProvider.put(StandardLlmModelProviderId.GOOGLE_GEMINI.id(), new GeminiChatModel(http, json));
        return chatModelByProvider;
    }

    /** Embeddings over the OpenAI-compatible endpoint, whatever the provider. */
    @Override
    public Optional<LlmEmbeddingModel> embedding() {
        return Optional.of(new OpenAiEmbeddingModel(http, json));
    }

    /** Transcription over the OpenAI-compatible endpoint, whatever the provider. */
    @Override
    public Optional<LlmTranscriptionModel> transcription() {
        return Optional.of(new OpenAiTranscriptionModel(http, json));
    }

    /** Stops the HTTP client's dispatcher threads and drops its idle connections. */
    @Override
    public void close() {
        http.dispatcher().executorService().shutdown();
        http.connectionPool().evictAll();
    }
}
