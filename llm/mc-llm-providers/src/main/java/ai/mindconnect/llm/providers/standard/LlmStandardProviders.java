package ai.mindconnect.llm.providers.standard;

import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.llm.management.api.domain.LlmProvider;
import ai.mindconnect.llm.management.api.domain.StandardLlmProvider;
import ai.mindconnect.llm.provider.spi.port.out.EmbeddingGateway;
import ai.mindconnect.llm.provider.spi.port.out.LlmGateway;
import ai.mindconnect.llm.provider.spi.port.out.LlmGatewayProvider;
import ai.mindconnect.llm.provider.spi.port.out.TranscriptionGateway;
import ai.mindconnect.llm.providers.anthropic.ClaudeGateway;
import ai.mindconnect.llm.providers.gemini.GeminiGateway;
import ai.mindconnect.llm.providers.openai.AzureOpenAiGateway;
import ai.mindconnect.llm.providers.openai.OpenAiCompatibleGateway;
import ai.mindconnect.llm.providers.openai.OpenAiEmbeddingsGateway;
import ai.mindconnect.llm.providers.openai.OpenAiResponsesGateway;
import ai.mindconnect.llm.providers.openai.OpenAiTranscriptionGateway;
import com.fasterxml.jackson.databind.ObjectMapper;
import okhttp3.OkHttpClient;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

/**
 * Our providers, one per provider family, so that whoever assembles a gateway
 * does not pick the gateway class for each of them. All share one HTTP client
 * and one mapper: okhttp wants one client per program, for its connection pool
 * and its dispatcher threads.
 *
 * <p>{@link #close()} shuts the HTTP client down, so its threads do not keep a
 * finished program alive. Close only providers that own their client, as those
 * from {@link #create()} do; a client shared with others is closed by its owner.
 */
public final class LlmStandardProviders implements LlmGatewayProvider {

    private final OkHttpClient http;
    private final ObjectMapper json;

    public LlmStandardProviders(OkHttpClient http, ObjectMapper json) {
        this.http = http;
        this.json = json;
    }

    /**
     * Our providers on an HTTP client and a mapper of their own, for a program that has neither.
     * The read timeout is long: a model that thinks before it streams its first token is silent
     * for a while, and okhttp's default of ten seconds would cut it off.
     */
    public static LlmStandardProviders create() {
        OkHttpClient http = new OkHttpClient.Builder()
                .connectTimeout(30, TimeUnit.SECONDS)
                .readTimeout(120, TimeUnit.SECONDS)
                .writeTimeout(30, TimeUnit.SECONDS)
                .build();
        return new LlmStandardProviders(http, new JsonMapperFactory(List.of()).create());
    }

    /**
     * A chat gateway for every provider. A provider without its own protocol
     * speaks the OpenAI-compatible one; OpenAI itself speaks the Responses API,
     * the only one where tools and reasoning go together.
     */
    @Override
    public Map<LlmProvider, LlmGateway> chatGateway() {
        LlmGateway compatible = new OpenAiCompatibleGateway(http, json);
        Map<LlmProvider, LlmGateway> gateways = new LinkedHashMap<>();
        for (StandardLlmProvider provider : StandardLlmProvider.values()) {
            gateways.put(provider, compatible);
        }
        gateways.put(StandardLlmProvider.OPENAI, new OpenAiResponsesGateway(http, json));
        gateways.put(StandardLlmProvider.ANTHROPIC, new ClaudeGateway(http, json));
        gateways.put(StandardLlmProvider.AZURE_OPENAI, new AzureOpenAiGateway(http, json));
        gateways.put(StandardLlmProvider.GOOGLE_GEMINI, new GeminiGateway(http, json));
        return gateways;
    }

    /** Embeddings over the OpenAI-compatible endpoint, whatever the config's provider. */
    @Override
    public Optional<EmbeddingGateway> embedding() {
        return Optional.of(new OpenAiEmbeddingsGateway(http, json));
    }

    /** Transcription over the OpenAI-compatible endpoint, whatever the config's provider. */
    @Override
    public Optional<TranscriptionGateway> transcription() {
        return Optional.of(new OpenAiTranscriptionGateway(http, json));
    }

    /** Stops the HTTP client's dispatcher threads and drops its idle connections. */
    @Override
    public void close() {
        http.dispatcher().executorService().shutdown();
        http.connectionPool().evictAll();
    }
}
