package ai.mindconnect.llm.model.assemblyai;

import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.llm.model.domain.LlmModelProviderId;
import ai.mindconnect.llm.model.port.out.LlmChatModel;
import ai.mindconnect.llm.model.port.out.LlmModelBundle;
import ai.mindconnect.llm.model.port.out.LlmSpeechModel;
import ai.mindconnect.llm.model.port.out.LlmTranscriptionModel;
import com.fasterxml.jackson.databind.ObjectMapper;
import okhttp3.OkHttpClient;

import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * AssemblyAI as a model bundle: speech-to-text and text-to-speech, for the configs whose provider is
 * {@link #PROVIDER}. Speech goes through {@link AssemblyAiSpeechModel}. For a transcription the config's
 * model picks the interface: a model of
 * {@link AssemblyAiSyncTranscriptionModel#MODELS} goes through the one-call Sync STT API, every other one
 * through the pre-recorded API. It has no chat model, and it leaves the transcription and the speech of every
 * other provider to the bundle that serves them. {@link #close()} stops the HTTP client of a bundle from
 * {@link #create()}; one built on a shared client is closed by the client's owner.
 */
public final class AssemblyAiModelBundle implements LlmModelBundle {

    /** The provider id a config names AssemblyAI with: the management API's {@code StandardLlmModelProvider.ASSEMBLYAI}. */
    public static final LlmModelProviderId PROVIDER = new LlmModelProviderId("ASSEMBLYAI");

    private final OkHttpClient http;
    private final AssemblyAiPreRecordedTranscriptionModel preRecordedTranscriptionModel;
    private final AssemblyAiSyncTranscriptionModel syncTranscriptionModel;
    private final AssemblyAiSpeechModel speechModel;

    public AssemblyAiModelBundle(OkHttpClient http, ObjectMapper json) {
        this.http = http;
        this.preRecordedTranscriptionModel = new AssemblyAiPreRecordedTranscriptionModel(http, json, TranscriptPolling.DEFAULT);
        this.syncTranscriptionModel = new AssemblyAiSyncTranscriptionModel(http, json);
        this.speechModel = new AssemblyAiSpeechModel(http, json);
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
        LlmTranscriptionModel byModel = (endpoint, request) ->
                transcriptionModelFor(request.model()).transcribe(endpoint, request);
        return Map.of(PROVIDER, byModel);
    }

    /** The model that serves a config naming {@code model}. */
    public LlmTranscriptionModel transcriptionModelFor(String model) {
        return AssemblyAiSyncTranscriptionModel.serves(model) ? syncTranscriptionModel : preRecordedTranscriptionModel;
    }

    @Override
    public Map<LlmModelProviderId, LlmSpeechModel> speechModelByProvider() {
        return Map.of(PROVIDER, speechModel);
    }

    @Override
    public void close() {
        http.dispatcher().executorService().shutdown();
        http.connectionPool().evictAll();
    }
}
