package ai.mindconnect.llm.model.standard.bundle;

import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.llm.model.domain.LlmModelProviderId;
import ai.mindconnect.llm.model.standard.StandardLlmModelProviderId;
import ai.mindconnect.llm.model.port.out.LlmEmbeddingModel;
import ai.mindconnect.llm.model.port.out.LlmChatModel;
import ai.mindconnect.llm.model.port.out.LlmModelBundle;
import ai.mindconnect.llm.model.port.out.LlmSpeechModel;
import ai.mindconnect.llm.model.port.out.LlmTranscriptionModel;
import ai.mindconnect.llm.model.standard.anthropic.ClaudeChatModel;
import ai.mindconnect.llm.model.standard.gemini.GeminiChatModel;
import ai.mindconnect.llm.model.standard.openai.AzureOpenAiChatModel;
import ai.mindconnect.llm.model.standard.openai.OpenAiCompatibleChatModel;
import ai.mindconnect.llm.model.standard.openai.OpenAiEmbeddingModel;
import ai.mindconnect.llm.model.standard.openai.OpenAiResponsesChatModel;
import ai.mindconnect.llm.model.standard.openai.OpenAiSpeechModel;
import ai.mindconnect.llm.model.standard.openai.OpenAiTranscriptionModel;
import com.fasterxml.jackson.databind.ObjectMapper;
import okhttp3.Cache;
import okhttp3.OkHttpClient;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Our models: a chat model per provider family, embedding, transcription and speech, so that
 * whoever assembles a gateway does not pick the model class for each provider. All
 * share one HTTP client and one mapper: okhttp wants one client per program, for its connection pool
 * and its dispatcher threads.
 *
 * <p>{@link #close()} shuts the HTTP client down and waits briefly for its threads, so they
 * neither keep a finished program alive nor outlive its class loader. Close only bundles that own their client, as those
 * from {@link #create()} do; a client shared with others is closed by its owner.
 */
public final class StandardLlmModelBundle implements LlmModelBundle {

    /** How long {@link #close()} waits for okhttp's threads, at most: long enough to wind down, short enough to exit. */
    private static final Duration CLOSE_WAIT = Duration.ofSeconds(2);
    private static final String OKHTTP_THREAD = "OkHttp ";
    private static final String IDLE_RUNNER_THREAD = "OkHttp TaskRunner";
    /** This client's dispatcher threads are awaited through its executor; another client's are none of ours. */
    private static final String DISPATCHER_THREAD = "OkHttp Dispatcher";

    private final OkHttpClient http;
    private final ObjectMapper json;

    public StandardLlmModelBundle(OkHttpClient http, ObjectMapper json) {
        this.http = http;
        this.json = json;
    }

    /**
     * Our models on an HTTP client and a mapper of their own, for a program that has neither.
     * The read timeout is long: a model that thinks before it streams its first token is silent
     * for a while, and okhttp's default of ten seconds would cut it off.
     */
    public static StandardLlmModelBundle create() {
        return create(new JsonMapperFactory(List.of()).create());
    }

    /** {@link #create()} with the program's own mapper, so a runtime keeps one. */
    public static StandardLlmModelBundle create(ObjectMapper json) {
        OkHttpClient http = new OkHttpClient.Builder()
                .connectTimeout(30, TimeUnit.SECONDS)
                .readTimeout(120, TimeUnit.SECONDS)
                .writeTimeout(30, TimeUnit.SECONDS)
                .build();
        return new StandardLlmModelBundle(http, json);
    }

    /**
     * A chat model for every provider. A provider without its own protocol
     * speaks the OpenAI-compatible one; OpenAI itself speaks the Responses API,
     * the only one where tools and reasoning go together. Each compatible model is
     * bound to its provider, which decides the quirks of that server.
     */
    @Override
    public Map<LlmModelProviderId, LlmChatModel> chatModels() {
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

    /** Embeddings over the OpenAI-compatible endpoint, for every provider. */
    @Override
    public Map<LlmModelProviderId, LlmEmbeddingModel> embeddingModels() {
        return forEveryProvider(new OpenAiEmbeddingModel(http, json));
    }

    /** Transcription over the OpenAI-compatible endpoint, for every provider. */
    @Override
    public Map<LlmModelProviderId, LlmTranscriptionModel> transcriptionModels() {
        return forEveryProvider(new OpenAiTranscriptionModel(http, json));
    }

    /** Text to speech over the OpenAI-compatible endpoint, for every provider. */
    @Override
    public Map<LlmModelProviderId, LlmSpeechModel> speechModels() {
        return forEveryProvider(new OpenAiSpeechModel(http, json));
    }

    private static <M> Map<LlmModelProviderId, M> forEveryProvider(M model) {
        Map<LlmModelProviderId, M> byProvider = new LinkedHashMap<>();
        for (StandardLlmModelProviderId provider : StandardLlmModelProviderId.values()) {
            byProvider.put(provider.id(), model);
        }
        return byProvider;
    }

    /**
     * Stops the HTTP client and waits briefly for its threads, so a program whose class loader goes
     * when {@code main} returns ({@code mvn exec:java}) does not see them fail to load okhttp's classes.
     * A call still running after the wait is left to finish on its own.
     */
    @Override
    public void close() {
        ExecutorService dispatcher = http.dispatcher().executorService();
        dispatcher.shutdown();
        Instant deadline = Instant.now().plus(CLOSE_WAIT);
        try {
            dispatcher.awaitTermination(CLOSE_WAIT.toMillis(), TimeUnit.MILLISECONDS);
            http.connectionPool().evictAll();
            awaitConnectionThreads(deadline);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            http.connectionPool().evictAll();
        }
        closeCache();
    }

    /**
     * Waits until the evicted connections' threads have let go. okhttp has no call for that: its
     * connection work runs on a runner shared by every client of the program, on threads named
     * after the peer while they work ({@code OkHttp api.openai.com}) and {@code OkHttp TaskRunner}
     * again once the work is done, so the name is all there is to wait by. A connection of another
     * client in this program may be waited for too, never past the deadline.
     */
    private static void awaitConnectionThreads(Instant deadline) throws InterruptedException {
        while (Instant.now().isBefore(deadline) && Thread.getAllStackTraces().keySet().stream()
                .map(Thread::getName).anyMatch(StandardLlmModelBundle::isConnectionThread)) {
            Thread.sleep(10);
        }
    }

    private static boolean isConnectionThread(String name) {
        return name.startsWith(OKHTTP_THREAD) && !name.equals(IDLE_RUNNER_THREAD) && !name.equals(DISPATCHER_THREAD);
    }

    private void closeCache() {
        Cache cache = http.cache();
        if (cache == null) return;
        try {
            cache.close();
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot close the HTTP cache", e);
        }
    }
}
