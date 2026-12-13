package ai.mindconnect.llm.model.assemblyai;

import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.llm.model.domain.LlmModelProviderId;
import ai.mindconnect.llm.model.port.out.LlmChatModel;
import ai.mindconnect.llm.model.port.out.LlmModelBundle;
import ai.mindconnect.llm.model.port.out.LlmTranscriptionModel;
import com.fasterxml.jackson.databind.ObjectMapper;
import okhttp3.OkHttpClient;

import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * AssemblyAI as a model bundle: speech-to-text only, for the configs whose provider is
 * {@link #PROVIDER}. It has no chat model, and it leaves the transcription of every other provider
 * to the bundle that serves it. {@link #close()} stops the HTTP client of a bundle from
 * {@link #create()}; one built on a shared client is closed by the client's owner.
 */
public final class AssemblyAiModelBundle implements LlmModelBundle {

    /** The provider id a config names AssemblyAI with: the management API's {@code StandardLlmModelProvider.ASSEMBLYAI}. */
    public static final LlmModelProviderId PROVIDER = new LlmModelProviderId("ASSEMBLYAI");

    private final OkHttpClient http;
    private final AssemblyAiTranscriptionModel transcriptionModel;

    public AssemblyAiModelBundle(OkHttpClient http, ObjectMapper json) {
        this.http = http;
        this.transcriptionModel = new AssemblyAiTranscriptionModel(http, json, TranscriptPolling.DEFAULT);
    }

    /** On an HTTP client and a mapper of its own, for a program that has neither. */
    public static AssemblyAiModelBundle create() {
        return create(new JsonMapperFactory(List.of()).create());
    }

    /** {@link #create()} with the program's own mapper. */
    public static AssemblyAiModelBundle create(ObjectMapper json) {
        OkHttpClient http = new OkHttpClient.Builder()
                .connectTimeout(30, TimeUnit.SECONDS)
                .readTimeout(120, TimeUnit.SECONDS)
                .writeTimeout(120, TimeUnit.SECONDS)
                .build();
        return new AssemblyAiModelBundle(http, json);
    }

    @Override
    public Map<LlmModelProviderId, LlmChatModel> chatModel() {
        return Map.of();
    }

    @Override
    public Map<LlmModelProviderId, LlmTranscriptionModel> transcriptionModelByProvider() {
        return Map.of(PROVIDER, transcriptionModel);
    }

    @Override
    public void close() {
        http.dispatcher().executorService().shutdown();
        http.connectionPool().evictAll();
    }
}
