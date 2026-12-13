package ai.mindconnect.llm.model.catalog;

import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.LlmConfigType;
import ai.mindconnect.llm.management.domain.LlmModelProvider;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/**
 * Asks a provider which models it serves, so a config can be pointed at one by
 * picking rather than by typing an id from memory. OpenAI-compatible servers,
 * Anthropic and Gemini each have their own listing shape and authentication; LM
 * Studio has a catalog of its own, and Azure OpenAI cannot be asked, as a config
 * there names a deployment. Never throws: an unreachable host, a wrong key or a
 * missing endpoint comes back as a {@link ModelListing} carrying the reason. The
 * call sits inside a form round-trip, hence the short timeouts and the brief cache.
 */
public class ProviderModelCatalog {

    private static final Logger log = LoggerFactory.getLogger(ProviderModelCatalog.class);

    /** How long an answer is reused. Long enough for one form session, short enough to stay honest. */
    static final Duration CACHE_TTL = Duration.ofSeconds(60);

    /**
     * AssemblyAI publishes no model listing; these are the models its documentation names as current
     * (2026-12): {@code universal-3-6-pro} of the Sync STT API, one call for a short utterance, and the
     * pre-recorded {@code assemblyai-stt-3-7}, the recommended one with 32 languages, and
     * {@code universal-2} with 99; for speech {@code assemblyai-tts-1-1}, its default with 25 languages, and
     * {@code assemblyai-tts-1} with six.
     */
    static final List<Model> ASSEMBLYAI_MODELS = List.of(
            Model.of("universal-3-6-pro", "universal-3-6-pro (sync, for conversations, 34 language codes)",
                    LlmConfigType.SPEECH_TO_TEXT),
            Model.of("assemblyai-stt-3-7", "assemblyai-stt-3-7 (recommended, 32 languages)", LlmConfigType.SPEECH_TO_TEXT),
            Model.of("universal-2", "universal-2 (99 languages)", LlmConfigType.SPEECH_TO_TEXT),
            Model.of("assemblyai-tts-1-1", "assemblyai-tts-1-1 (default, 25 languages)", LlmConfigType.TEXT_TO_SPEECH),
            Model.of("assemblyai-tts-1", "assemblyai-tts-1 (6 languages)", LlmConfigType.TEXT_TO_SPEECH));

    private final ModelListingReader reader;
    private final ConcurrentHashMap<String, Cached> cache = new ConcurrentHashMap<>();

    public ProviderModelCatalog(OkHttpClient httpClient, ObjectMapper objectMapper) {
        this.reader = new ModelListingReader(httpClient, objectMapper);
    }

    /**
     * One model a provider offers.
     *
     * @param id                  what goes into a config's {@code model}
     * @param label               what the dropdown shows
     * @param type                the config type it fits, or {@code null} when the
     *                            listing does not say — such a model is offered for
     *                            every type, since guessing it away would hide it
     * @param contextWindowTokens the input window the listing reports, or {@code null}
     */
    public record Model(String id, String label, LlmConfigType type, Integer contextWindowTokens) {

        public static Model of(String id, String label, LlmConfigType type) {
            return new Model(id, label, type, null);
        }

        /** Does this model fit a config of the given type? An unclassified model fits any. */
        public boolean appliesTo(LlmConfigType configType) {
            return type == null || type == configType;
        }
    }

    /**
     * Can this provider be asked for its models at all? False for LM Studio,
     * which has a richer catalog of its own, and for Azure OpenAI, whose
     * configs name deployments rather than models.
     */
    public static boolean supports(LlmModelProvider provider) {
        return provider != null
                && provider != StandardLlmModelProvider.LM_STUDIO
                && provider != StandardLlmModelProvider.AZURE_OPENAI;
    }

    /**
     * Does a listing at this provider need an API key to answer? Local servers
     * do not, OpenRouter publishes its catalog to anyone, and AssemblyAI's is a fixed list.
     */
    public static boolean needsApiKey(LlmModelProvider provider) {
        return provider != StandardLlmModelProvider.OLLAMA && provider != StandardLlmModelProvider.OPENROUTER
                && provider != StandardLlmModelProvider.ASSEMBLYAI;
    }

    /**
     * The models {@code config}'s provider offers. Pass a config whose
     * {@code apiKey} is already resolved: this sends it as it stands.
     */
    public ModelListing<Model> fetch(LlmConfig config) {
        if (config == null || !supports(config.provider())) {
            return ModelListing.unavailable(null, "This provider does not publish a model list");
        }
        LlmModelProvider provider = config.provider();
        String baseUrl = normalise(provider.baseUrlOr(config.baseUrl()));
        if (provider == StandardLlmModelProvider.ASSEMBLYAI) {
            return new ModelListing<>(baseUrl, ASSEMBLYAI_MODELS, null);
        }
        if (baseUrl == null || HttpUrl.parse(baseUrl) == null) {
            // "localhost:11434" or "api.mistral.ai" typed without a scheme —
            // OkHttp would throw on it, and the form should say why instead.
            return ModelListing.unavailable(baseUrl, "not a URL — it has to start with http:// or https://");
        }
        String apiKey = config.apiKey();
        if (needsApiKey(provider) && (apiKey == null || apiKey.isBlank())) {
            return ModelListing.unavailable(baseUrl, "no API key yet");
        }

        String cacheKey = provider.id() + "|" + baseUrl + "|"
                + Integer.toHexString(Objects.hashCode(apiKey));
        Cached cached = cache.get(cacheKey);
        if (cached != null && !cached.isExpired()) return cached.catalog();

        ModelListing<Model> catalog = ask(provider, baseUrl, apiKey);
        cache.put(cacheKey, new Cached(catalog, System.currentTimeMillis() + CACHE_TTL.toMillis()));
        return catalog;
    }

    private ModelListing<Model> ask(LlmModelProvider provider, String baseUrl, String apiKey) {
        try {
            if (provider == StandardLlmModelProvider.ANTHROPIC) {
                return new ModelListing<>(baseUrl, parseAnthropic(reader.read(anthropicRequest(baseUrl, apiKey))), null);
            }
            if (provider == StandardLlmModelProvider.GOOGLE_GEMINI) {
                return new ModelListing<>(baseUrl, parseGemini(reader.read(geminiRequest(baseUrl, apiKey))), null);
            }
            return new ModelListing<>(baseUrl, parseOpenAi(reader.read(openAiRequest(baseUrl, apiKey))), null);
        } catch (IOException e) {
            String reason = redact(e.getMessage(), apiKey);
            log.debug("Model listing for {} at {} failed: {}", provider, baseUrl, reason);
            return ModelListing.unavailable(baseUrl, reason);
        } catch (IllegalArgumentException e) {
            // The URL was checked in fetch, so this is a header OkHttp refuses —
            // a key with a line break pasted in. Its message may quote the key.
            log.debug("Model listing for {} at {} could not be requested", provider, baseUrl);
            return ModelListing.unavailable(baseUrl,
                    "the request could not be built — does the API key contain a line break or a stray character?");
        }
    }

    /**
     * The error text with the key cut out. The form shows it and the log keeps
     * it, and neither may carry a secret — Gemini's key travels in the URL, and
     * an I/O error can quote whatever it was sent.
     */
    static String redact(String message, String apiKey) {
        if (message == null) return "request failed";
        if (apiKey == null || apiKey.isBlank()) return message;
        return message.replace(apiKey, "***");
    }

    private static Request openAiRequest(String baseUrl, String apiKey) {
        Request.Builder request = new Request.Builder().url(baseUrl + "/v1/models").get();
        if (apiKey != null && !apiKey.isBlank()) request.header("Authorization", "Bearer " + apiKey);
        return request.build();
    }

    private static Request anthropicRequest(String baseUrl, String apiKey) {
        return new Request.Builder()
                .url(baseUrl + "/v1/models?limit=1000")
                .header("x-api-key", apiKey == null ? "" : apiKey)
                .header("anthropic-version", "2023-06-01")
                .get()
                .build();
    }

    private static Request geminiRequest(String baseUrl, String apiKey) {
        return new Request.Builder()
                .url(baseUrl + "/v1beta/models?pageSize=200&key=" + (apiKey == null ? "" : apiKey))
                .get()
                .build();
    }

    /** {@code {"data":[{"id":"gpt-4o"}]}} — the shape every OpenAI-compatible API answers. */
    List<Model> parseOpenAi(JsonNode root) throws IOException {
        JsonNode data = root.path("data");
        if (!data.isArray()) throw new IOException("Unexpected /v1/models answer: no 'data' array");
        List<Model> models = new ArrayList<>();
        for (JsonNode m : data) {
            String id = m.path("id").asText(null);
            if (id == null || id.isBlank() || fitsNoConfigType(id)) continue;
            // OpenRouter is the one that says more: a display name and the window.
            String name = m.path("name").asText(null);
            Integer context = ModelListingReader.intOrNull(m.path("context_length"));
            if (context == null) context = ModelListingReader.intOrNull(m.path("context_window"));
            models.add(new Model(id, label(id, name, context), typeOf(id), context));
        }
        models.sort(Comparator.comparing(Model::id));
        return models;
    }

    /** {@code {"data":[{"id":…,"display_name":…}]}} — Anthropic lists chat models only. */
    List<Model> parseAnthropic(JsonNode root) throws IOException {
        JsonNode data = root.path("data");
        if (!data.isArray()) throw new IOException("Unexpected /v1/models answer: no 'data' array");
        List<Model> models = new ArrayList<>();
        for (JsonNode m : data) {
            String id = m.path("id").asText(null);
            if (id == null || id.isBlank()) continue;
            models.add(Model.of(id, label(id, m.path("display_name").asText(null), null),
                    LlmConfigType.CHAT));
        }
        return models;
    }

    /**
     * {@code {"models":[{"name":"models/gemini-2.0-flash",…}]}}. The id a config
     * needs is the name without its {@code models/} prefix, and
     * {@code supportedGenerationMethods} is what separates a chat model from an
     * embedding one.
     */
    List<Model> parseGemini(JsonNode root) throws IOException {
        JsonNode data = root.path("models");
        if (!data.isArray()) throw new IOException("Unexpected /v1beta/models answer: no 'models' array");
        List<Model> models = new ArrayList<>();
        for (JsonNode m : data) {
            String name = m.path("name").asText(null);
            if (name == null || name.isBlank()) continue;
            String id = name.startsWith("models/") ? name.substring("models/".length()) : name;
            if (fitsNoConfigType(id)) continue;
            boolean chat = false;
            boolean embedding = false;
            for (JsonNode method : m.path("supportedGenerationMethods")) {
                String value = method.asText("");
                chat |= "generateContent".equals(value) || "streamGenerateContent".equals(value);
                embedding |= "embedContent".equals(value) || "embedText".equals(value);
            }
            // The id first: a speech model answers generateContent too, yet is no chat model.
            LlmConfigType byId = typeOf(id);
            LlmConfigType type = byId != null ? byId
                    : chat ? LlmConfigType.CHAT : embedding ? LlmConfigType.EMBEDDING : null;
            Integer context = ModelListingReader.intOrNull(m.path("inputTokenLimit"));
            models.add(new Model(id, label(id, m.path("displayName").asText(null), context),
                    type, context));
        }
        return models;
    }

    /**
     * What an id says about the model's job. Only the unmistakable cases are
     * classified — anything else stays {@code null} and is offered for every
     * config type, because a listing that says nothing is no reason to hide a
     * model from the admin who knows better.
     */
    static LlmConfigType typeOf(String id) {
        String lower = id.toLowerCase(Locale.ROOT);
        if (lower.contains("embed")) return LlmConfigType.EMBEDDING;
        if (lower.contains("whisper") || lower.contains("transcribe")) return LlmConfigType.SPEECH_TO_TEXT;
        if (TTS.matcher(lower).find()) return LlmConfigType.TEXT_TO_SPEECH;
        return null;
    }

    /** {@code tts-1}, {@code gpt-4o-mini-tts}: "tts" as a word of the id, not inside one. */
    private static final Pattern TTS = Pattern.compile("(^|[-_/.])tts([-_.]|$)");

    /**
     * Ids of models no config can use: image and video generators,
     * moderation, realtime and computer-use models, and the legacy completion
     * models that predate chat. Providers list them next to their chat models,
     * but a chat call to one fails, and there is no config type for what they do.
     */
    private static final Pattern NO_CONFIG_TYPE = Pattern.compile(
            "dall-e|gpt-image|chatgpt-image|imagen|(^|/)veo-|(^|/)sora"
                    + "|moderation|realtime|computer-use"
                    + "|(^|/)(babbage|davinci)-\\d+$|(^|/)gpt-3\\.5-turbo-instruct");

    /** Is this a model none of the config types can call? See {@link #NO_CONFIG_TYPE}. */
    static boolean fitsNoConfigType(String id) {
        return NO_CONFIG_TYPE.matcher(id.toLowerCase(Locale.ROOT)).find();
    }

    /** {@code gpt-4o · GPT-4o · 128k} — id first, since that is what the config stores. */
    static String label(String id, String displayName, Integer contextTokens) {
        StringBuilder label = new StringBuilder(id);
        if (displayName != null && !displayName.isBlank() && !displayName.equals(id)) {
            label.append(" · ").append(displayName);
        }
        if (contextTokens != null && contextTokens > 0) {
            label.append(" · ").append(contextTokens >= 1000 ? (contextTokens / 1000) + "k" : contextTokens);
        }
        return label.toString();
    }

    /** The base URL as typed, trimmed and without the API path. */
    static String normalise(String baseUrl) {
        if (baseUrl == null) return null;
        return ModelListingReader.withoutApiPath(baseUrl.trim());
    }

    private record Cached(ModelListing<Model> catalog, long expiresAtMillis) {
        boolean isExpired() {
            return System.currentTimeMillis() > expiresAtMillis;
        }
    }
}
