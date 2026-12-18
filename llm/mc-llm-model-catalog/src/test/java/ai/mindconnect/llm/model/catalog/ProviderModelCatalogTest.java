package ai.mindconnect.llm.model.catalog;

import ai.mindconnect.llm.management.domain.LlmConfigType;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;
import com.fasterxml.jackson.databind.ObjectMapper;
import okhttp3.OkHttpClient;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.LlmConfigId;
import com.fasterxml.jackson.databind.JsonNode;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.util.Map;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.function.Executable;

/** Reading a provider's model list: the three answer shapes and what they mean. */
class ProviderModelCatalogTest {

    private final ProviderModelCatalog catalog = new ProviderModelCatalog(new OkHttpClient(), TestJson.MAPPER);
    private final ObjectMapper json = TestJson.MAPPER;

    private JsonNode parse(String body) throws Exception {
        return json.readTree(body);
    }

    @Test
    void anOpenAiCompatibleListingBecomesOptions() throws Exception {
        List<ProviderModelCatalog.Model> models = catalog.parseOpenAi(parse("""
                {"object":"list","data":[
                  {"id":"gpt-4o","object":"model"},
                  {"id":"text-embedding-3-small","object":"model"},
                  {"id":"whisper-1","object":"model"}]}
                """));

        assertThat(models).extracting(ProviderModelCatalog.Model::id)
                .containsExactly("gpt-4o", "text-embedding-3-small", "whisper-1");
        var forChat = new ModelListing<>("https://api.openai.com", models, null)
                .models().stream().filter(m -> m.appliesTo(LlmConfigType.CHAT)).toList();
        assertThat(forChat).extracting(ProviderModelCatalog.Model::id)
                .as("an embedding and a transcription model are not chat models")
                .containsExactly("gpt-4o");
    }

    @Test
    void aListingThatSaysMoreCarriesTheNameAndTheWindow() throws Exception {
        // OpenRouter answers with a display name and the context window.
        List<ProviderModelCatalog.Model> models = catalog.parseOpenAi(parse("""
                {"data":[{"id":"anthropic/claude-sonnet-4.6","name":"Claude Sonnet 4.6",
                          "context_length":200000}]}
                """));

        assertThat(models).singleElement().satisfies(m -> {
            assertThat(m.contextWindowTokens()).isEqualTo(200000);
            assertThat(m.label()).contains("anthropic/claude-sonnet-4.6")
                    .contains("Claude Sonnet 4.6").contains("200k");
        });
    }

    @Test
    void assemblyAiOffersItsTranscriptionAndSpeechModelsWithoutAskingAndWithoutAKey() {
        LlmConfig config = LlmConfig.of("assemblyai", StandardLlmModelProvider.ASSEMBLYAI, "assemblyai-stt-3-7")
                .withType(LlmConfigType.SPEECH_TO_TEXT);

        ModelListing<ProviderModelCatalog.Model> listing = catalog.fetch(config);

        assertThat(listing.available()).isTrue();
        assertThat(listing.baseUrl()).as("the model's interface decides the host").isNull();
        assertThat(listing.models()).filteredOn(model -> model.appliesTo(LlmConfigType.SPEECH_TO_TEXT))
                .extracting(ProviderModelCatalog.Model::id)
                .containsExactly("universal-3-6-pro", "assemblyai-stt-3-7", "universal-2");
        assertThat(listing.models()).filteredOn(model -> model.appliesTo(LlmConfigType.TEXT_TO_SPEECH))
                .extracting(ProviderModelCatalog.Model::id)
                .containsExactly("assemblyai-tts-1-1", "assemblyai-tts-1");
        assertThat(listing.models()).noneMatch(model -> model.appliesTo(LlmConfigType.CHAT));
        assertThat(ProviderModelCatalog.needsApiKey(StandardLlmModelProvider.ASSEMBLYAI)).isFalse();
    }

    @Test
    void anAnthropicListingIsAllChatModels() throws Exception {
        List<ProviderModelCatalog.Model> models = catalog.parseAnthropic(parse("""
                {"data":[{"type":"model","id":"claude-sonnet-4-6","display_name":"Claude Sonnet 4.6"}]}
                """));

        assertThat(models).singleElement().satisfies(m -> {
            assertThat(m.id()).isEqualTo("claude-sonnet-4-6");
            assertThat(m.type()).isEqualTo(LlmConfigType.CHAT);
            assertThat(m.label()).isEqualTo("claude-sonnet-4-6 · Claude Sonnet 4.6");
        });
    }

    @Test
    void aGeminiListingLosesItsPrefixAndIsSortedByWhatItCanDo() throws Exception {
        List<ProviderModelCatalog.Model> models = catalog.parseGemini(parse("""
                {"models":[
                  {"name":"models/gemini-2.0-flash","displayName":"Gemini 2.0 Flash",
                   "inputTokenLimit":1048576,
                   "supportedGenerationMethods":["generateContent","streamGenerateContent"]},
                  {"name":"models/text-embedding-004","displayName":"Text Embedding 004",
                   "supportedGenerationMethods":["embedContent"]}]}
                """));

        assertThat(models).extracting(ProviderModelCatalog.Model::id)
                .as("a config stores the id without the models/ prefix")
                .containsExactly("gemini-2.0-flash", "text-embedding-004");
        assertThat(models.get(0).type()).isEqualTo(LlmConfigType.CHAT);
        assertThat(models.get(0).contextWindowTokens()).isEqualTo(1048576);
        assertThat(models.get(1).type()).isEqualTo(LlmConfigType.EMBEDDING);
    }

    @Test
    void anUnclassifiedModelIsOfferedForEveryType() {
        var model = ProviderModelCatalog.Model.of("mystral-next", "mystral-next", null);

        assertThat(model.appliesTo(LlmConfigType.CHAT)).isTrue();
        assertThat(model.appliesTo(LlmConfigType.EMBEDDING)).isTrue();
        assertThat(ProviderModelCatalog.typeOf("mistral-embed")).isEqualTo(LlmConfigType.EMBEDDING);
        assertThat(ProviderModelCatalog.typeOf("gpt-4o-transcribe"))
                .isEqualTo(LlmConfigType.SPEECH_TO_TEXT);
        assertThat(ProviderModelCatalog.typeOf("gpt-4o-mini-tts")).isEqualTo(LlmConfigType.TEXT_TO_SPEECH);
        assertThat(ProviderModelCatalog.typeOf("tts-1-hd")).isEqualTo(LlmConfigType.TEXT_TO_SPEECH);
        assertThat(ProviderModelCatalog.typeOf("mistral-large-latest")).isNull();
    }

    @Test
    void aBodyThatIsNotAListingIsReportedRatherThanParsedIntoNothing() {
        assertThatThrows(() -> catalog.parseOpenAi(parse("{\"error\":\"nope\"}")));
        assertThatThrows(() -> catalog.parseGemini(parse("{\"data\":[]}")));
    }

    private static void assertThatThrows(Executable call) {
        Assertions.assertThrows(Exception.class, call);
    }

    @Test
    void everyProviderButLmStudioAndAzureCanBeAsked() {
        assertThat(ProviderModelCatalog.supports(StandardLlmModelProvider.MISTRAL)).isTrue();
        assertThat(ProviderModelCatalog.supports(StandardLlmModelProvider.GROQ)).isTrue();
        assertThat(ProviderModelCatalog.supports(StandardLlmModelProvider.ANTHROPIC)).isTrue();
        assertThat(ProviderModelCatalog.supports(StandardLlmModelProvider.LM_STUDIO))
                .as("LM Studio has a richer catalog of its own").isFalse();
        assertThat(ProviderModelCatalog.supports(StandardLlmModelProvider.AZURE_OPENAI))
                .as("Azure configs name deployments, not models").isFalse();
        assertThat(ProviderModelCatalog.supports(null)).isFalse();
    }

    @Test
    void aProviderThatNeedsAKeyIsNotAskedWithoutOne() {
        var answer = catalog.fetch(LlmConfig.of("m", StandardLlmModelProvider.MISTRAL, "x")
                .withApiKey(null));

        assertThat(answer.available()).isFalse();
        assertThat(answer.error()).contains("no API key");
        assertThat(answer.baseUrl()).isEqualTo("https://api.mistral.ai");
    }

    @Test
    void aFailedGeminiListingDoesNotShowTheKeyThatTravelsInItsUrl() throws Exception {
        var server = HttpServer.create(
                new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            byte[] body = "{\"error\":{\"code\":400,\"message\":\"API key not valid\"}}".getBytes();
            exchange.sendResponseHeaders(400, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
        try {
            String baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();
            var config = new LlmConfig(
                    LlmConfigId.random(), "g", StandardLlmModelProvider.GOOGLE_GEMINI,
                    "gemini-2.5-flash", baseUrl, "AIzaSECRET", 0.7, 8192, Map.of(), null,
                    false, null, null, null, null, null, List.of(), null);

            var answer = catalog.fetch(config);

            assertThat(answer.available()).isFalse();
            assertThat(answer.error()).contains("HTTP 400").doesNotContain("AIzaSECRET").doesNotContain("key=");
        } finally {
            server.stop(0);
        }
    }

    @Test
    void aBaseUrlWithoutSchemeIsReportedInsteadOfThrown() {
        var answer = catalog.fetch(LlmConfig.of("o", StandardLlmModelProvider.OLLAMA, "llama3")
                .withBaseUrl("localhost:11434"));

        assertThat(answer.available()).isFalse();
        assertThat(answer.error()).contains("http://");
    }

    @Test
    void aKeyAnHttpHeaderCannotCarryIsReportedWithoutQuotingIt() {
        var answer = catalog.fetch(LlmConfig.of("c", StandardLlmModelProvider.ANTHROPIC, "claude-opus-5")
                .withApiKey("sk-ant-SECRET\n"));

        assertThat(answer.available()).isFalse();
        assertThat(answer.error()).contains("API key").doesNotContain("SECRET");
    }

    @Test
    void theKeyIsCutFromWhatAnErrorSays() {
        assertThat(ProviderModelCatalog.redact("failed for ...?key=AIzaSECRET", "AIzaSECRET"))
                .isEqualTo("failed for ...?key=***");
        assertThat(ModelListingReader.shown(okhttp3.HttpUrl.get(
                "https://generativelanguage.googleapis.com/v1beta/models?pageSize=200&key=AIzaSECRET")))
                .isEqualTo("https://generativelanguage.googleapis.com/v1beta/models");
    }

    @Test
    void openRouterAndLocalServersAreAskedWithoutAKey() {
        assertThat(ProviderModelCatalog.needsApiKey(StandardLlmModelProvider.OPENROUTER))
                .as("OpenRouter's catalog is public").isFalse();
        assertThat(ProviderModelCatalog.needsApiKey(StandardLlmModelProvider.OLLAMA)).isFalse();
        assertThat(ProviderModelCatalog.needsApiKey(StandardLlmModelProvider.TOGETHER)).isTrue();
    }

    @Test
    void modelsNoConfigCanCallAreLeftOutOfTheListing() throws Exception {
        List<ProviderModelCatalog.Model> models = catalog.parseOpenAi(parse("""
                {"data":[
                  {"id":"gpt-4o"},{"id":"gpt-4o-mini-tts"},{"id":"tts-1-hd"},{"id":"dall-e-3"},
                  {"id":"gpt-image-1"},{"id":"chatgpt-image-latest"},{"id":"omni-moderation-latest"},
                  {"id":"gpt-realtime"},{"id":"computer-use-preview"},{"id":"babbage-002"},
                  {"id":"davinci-002"},{"id":"gpt-3.5-turbo-instruct"},{"id":"sora-2"},
                  {"id":"gpt-4o-transcribe"},{"id":"text-embedding-3-small"},{"id":"gpt-3.5-turbo"},
                  {"id":"meta-llama/llama-3.3-70b-instruct"},{"id":"mistral-small-latest"}]}
                """));

        assertThat(models).extracting(ProviderModelCatalog.Model::id)
                .as("image, moderation, realtime and legacy completion models are no config's model")
                .containsExactly("gpt-3.5-turbo", "gpt-4o", "gpt-4o-mini-tts", "gpt-4o-transcribe",
                        "meta-llama/llama-3.3-70b-instruct", "mistral-small-latest", "text-embedding-3-small",
                        "tts-1-hd");

        List<ProviderModelCatalog.Model> gemini = catalog.parseGemini(parse("""
                {"models":[
                  {"name":"models/gemini-2.5-flash","supportedGenerationMethods":["generateContent"]},
                  {"name":"models/gemini-2.5-flash-preview-tts","supportedGenerationMethods":["generateContent"]},
                  {"name":"models/imagen-4.0-generate-001","supportedGenerationMethods":["predict"]},
                  {"name":"models/veo-3.0-generate-001","supportedGenerationMethods":["predictLongRunning"]}]}
                """));
        assertThat(gemini).extracting(ProviderModelCatalog.Model::id)
                .containsExactly("gemini-2.5-flash", "gemini-2.5-flash-preview-tts");
    }

    @Test
    void aTextToSpeechModelIsOfferedForSpeechConfigsAndNotForChat() throws Exception {
        List<ProviderModelCatalog.Model> models = catalog.parseOpenAi(parse("""
                {"data":[{"id":"gpt-4o"},{"id":"gpt-4o-mini-tts"},{"id":"tts-1"},{"id":"whisper-1"}]}
                """));
        List<ProviderModelCatalog.Model> gemini = catalog.parseGemini(parse("""
                {"models":[
                  {"name":"models/gemini-2.5-flash","supportedGenerationMethods":["generateContent"]},
                  {"name":"models/gemini-2.5-flash-preview-tts","supportedGenerationMethods":["generateContent"]}]}
                """));

        assertThat(models.stream().filter(m -> m.appliesTo(LlmConfigType.TEXT_TO_SPEECH)))
                .as("gpt-4o says nothing about its job, so it is offered for every type")
                .extracting(ProviderModelCatalog.Model::id).containsExactly("gpt-4o", "gpt-4o-mini-tts", "tts-1");
        assertThat(models.stream().filter(m -> m.appliesTo(LlmConfigType.CHAT)))
                .extracting(ProviderModelCatalog.Model::id).containsExactly("gpt-4o");
        assertThat(gemini.stream().filter(m -> m.appliesTo(LlmConfigType.CHAT)))
                .as("a Gemini speech model answers generateContent, yet is no chat model")
                .extracting(ProviderModelCatalog.Model::id).containsExactly("gemini-2.5-flash");
    }

    @Test
    void theBaseUrlIsTakenAsTheProviderRootWhateverWasTyped() {
        assertThat(ProviderModelCatalog.normalise("https://api.mistral.ai/v1/"))
                .isEqualTo("https://api.mistral.ai");
        assertThat(ProviderModelCatalog.normalise("http://localhost:11434/"))
                .isEqualTo("http://localhost:11434");
    }
}
