package ai.mindconnect.llm.management.domain;

import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

/**
 * The providers mindconnect ships. Each constant also declares the {@link AdditionalParamSpec}s
 * its chat model reads from {@link LlmConfig#additionalParams()} — the single place
 * that documents the generic map, consumed by the admin UI form and the
 * providers endpoint of the REST API.
 */
public enum StandardLlmModelProvider implements LlmModelProvider {
    LM_STUDIO("http://localhost:1234", Set.of(LlmCapability.TOOL_CALLING), ReasoningParams.CHAT),
    OPENAI("https://api.openai.com",
            Set.of(LlmCapability.TOOL_CALLING, LlmCapability.VISION, LlmCapability.DOCUMENTS),
            ReasoningParams.OPENAI),
    /**
     * OpenAI through Chat Completions instead of the Responses API that
     * {@link #OPENAI} speaks — for a proxy that only knows Chat Completions,
     * or to compare. Chat only; from gpt-5.6 on OpenAI refuses tools together
     * with reasoning here.
     */
    OPENAI_CHAT_COMPLETIONS("https://api.openai.com",
            Set.of(LlmCapability.TOOL_CALLING, LlmCapability.VISION, LlmCapability.DOCUMENTS),
            ReasoningParams.CHAT),
    /**
     * No default: the endpoint is the customer's own resource, {@code https://<resource>.openai.azure.com}.
     * A config's model is the Azure deployment name, which the URL carries in place of a model id.
     */
    AZURE_OPENAI(null, Set.of(LlmCapability.TOOL_CALLING, LlmCapability.VISION), ReasoningParams.CHAT),
    GROQ("https://api.groq.com/openai", Set.of(LlmCapability.TOOL_CALLING),
            ReasoningParams.CHAT_AND_SPEECH),
    ANTHROPIC("https://api.anthropic.com",
            Set.of(LlmCapability.TOOL_CALLING, LlmCapability.VISION, LlmCapability.DOCUMENTS), List.of(
            AdditionalParamSpec.select("thinking", "Thinking",
                    List.of("adaptive", "disabled"),
                    "Anthropic adaptive thinking. 'adaptive' enables reasoning + interleaved "
                            + "thinking (Opus 4.7/4.8). Leave at 'default' to omit.",
                    LlmConfigType.CHAT),
            AdditionalParamSpec.select("effort", "Effort",
                    List.of("low", "medium", "high", "xhigh", "max"),
                    "Reasoning depth / token spend. Only applies when thinking is set. "
                            + "Leave at 'default' to omit.",
                    LlmConfigType.CHAT))),
    OLLAMA("http://localhost:11434", Set.of(LlmCapability.TOOL_CALLING), ReasoningParams.CHAT),
    MISTRAL("https://api.mistral.ai", Set.of(LlmCapability.TOOL_CALLING), ReasoningParams.CHAT),
    DEEPSEEK("https://api.deepseek.com", Set.of(LlmCapability.TOOL_CALLING), ReasoningParams.CHAT),
    TOGETHER("https://api.together.xyz", Set.of(LlmCapability.TOOL_CALLING), ReasoningParams.CHAT),
    OPENROUTER("https://openrouter.ai/api", Set.of(LlmCapability.TOOL_CALLING), ReasoningParams.CHAT),
    PERPLEXITY("https://api.perplexity.ai", Set.of(LlmCapability.TOOL_CALLING), ReasoningParams.CHAT),
    FIREWORKS("https://api.fireworks.ai/inference", Set.of(LlmCapability.TOOL_CALLING), ReasoningParams.CHAT),
    /** xAI, the Grok models. Its API is OpenAI-compatible. */
    XAI("https://api.x.ai", Set.of(LlmCapability.TOOL_CALLING, LlmCapability.VISION), ReasoningParams.CHAT),
    /**
     * Moonshot AI, the Kimi models. OpenAI-compatible; the mainland-China
     * endpoint is {@code https://api.moonshot.cn}, which a config sets as its
     * base URL. Only tool calling by default — the Kimi line is mixed, and a
     * config for a vision model declares {@code VISION} itself.
     */
    MOONSHOT("https://api.moonshot.ai", Set.of(LlmCapability.TOOL_CALLING), ReasoningParams.CHAT),
    GOOGLE_GEMINI("https://generativelanguage.googleapis.com",
            Set.of(LlmCapability.TOOL_CALLING, LlmCapability.VISION, LlmCapability.DOCUMENTS,
            LlmCapability.AUDIO_INPUT)),
    /**
     * AssemblyAI, speech-to-text and text-to-speech, through its own APIs rather than the OpenAI-compatible
     * one; its models live in {@code mc-llm-model-assemblyai}. No default base URL: the interface decides
     * the host — Sync STT ({@code https://sync.assemblyai.com}), pre-recorded
     * ({@code https://api.assemblyai.com}) or speech ({@code https://tts.us.assemblyai.com}). For the EU a
     * config sets {@code https://sync.eu.assemblyai.com}, {@code https://api.eu.assemblyai.com} or
     * {@code https://tts.eu.assemblyai.com}.
     */
    ASSEMBLYAI(null, Set.of(), SpeechParams.ASSEMBLYAI);

    private final String defaultBaseUrl;
    private final Set<LlmCapability> defaultCapabilities;
    private final List<AdditionalParamSpec> additionalParams;

    StandardLlmModelProvider(String defaultBaseUrl, Set<LlmCapability> defaultCapabilities) {
        this(defaultBaseUrl, defaultCapabilities, List.of());
    }

    StandardLlmModelProvider(String defaultBaseUrl, Set<LlmCapability> defaultCapabilities,
                List<AdditionalParamSpec> additionalParams) {
        this.defaultBaseUrl = defaultBaseUrl;
        this.defaultCapabilities = defaultCapabilities.isEmpty() ? Set.of()
                : Collections.unmodifiableSet(EnumSet.copyOf(defaultCapabilities));
        this.additionalParams = additionalParams;
    }

    /** The enum name, what a stored config holds as its provider. */
    @Override
    public String id() {
        return name();
    }

    @Override
    public String defaultBaseUrl() {
        return defaultBaseUrl;
    }


    /**
     * Is this URL just some provider's default rather than an endpoint someone
     * chose? The form uses it to decide whether switching the provider may
     * replace the base URL in place: a default may be overwritten, a hand-typed
     * proxy or local URL may not.
     */
    public static boolean isADefaultBaseUrl(String baseUrl) {
        if (baseUrl == null || baseUrl.isBlank()) return true;
        String trimmed = baseUrl.trim();
        for (StandardLlmModelProvider provider : values()) {
            if (trimmed.equals(provider.defaultBaseUrl)) return true;
        }
        return false;
    }

    /**
     * What a config of this provider is taken to read and do when it declares
     * nothing itself ({@link LlmConfig#capabilities()} is {@code null}): the
     * provider's current mainstream models. Cloud providers whose models all
     * read images and PDFs get {@code VISION} and {@code DOCUMENTS}; hosts of
     * arbitrary models (local servers, routers) only {@code TOOL_CALLING}, since
     * what runs there is anyone's guess — declare it on the config. A declared
     * set, empty included, always wins over this default.
     */
    @Override
    public Set<LlmCapability> defaultCapabilities() {
        return defaultCapabilities;
    }

    /**
     * The provider as a person picks it from a list. The enum name for most of
     * them — it <em>is</em> the vendor's name — but a vendor whose models go by
     * another name says both, so that somebody looking for Grok or Kimi finds
     * the company that serves it.
     */
    @Override
    public String label() {
        return switch (this) {
            case XAI -> "XAI (Grok)";
            case MOONSHOT -> "MOONSHOT (Kimi)";
            case ASSEMBLYAI -> "ASSEMBLYAI (speech to text, text to speech)";
            default -> name();
        };
    }

    /** The additional-parameter fields this provider's chat model understands. */
    @Override
    public List<AdditionalParamSpec> additionalParams() {
        return additionalParams;
    }

    /** AssemblyAI only transcribes and speaks; every other provider of ours is offered for every type. */
    @Override
    public boolean serves(LlmConfigType type) {
        return this != ASSEMBLYAI || type == LlmConfigType.SPEECH_TO_TEXT || type == LlmConfigType.TEXT_TO_SPEECH;
    }

    /** LM Studio's server keeps answers short by default; Anthropic and Gemini models write long ones. */
    @Override
    public int defaultMaxOutputTokens() {
        return switch (this) {
            case LM_STUDIO -> 2048;
            case ANTHROPIC, GOOGLE_GEMINI -> 8192;
            default -> 4096;
        };
    }

    /**
     * The window the provider's mainstream models share. Unknown for OpenAI, whose windows differ from
     * one model to the next, and for hosts of arbitrary models, except LM Studio, whose server context
     * a config should match.
     */
    @Override
    public Integer defaultContextWindowTokens() {
        return switch (this) {
            case LM_STUDIO -> 131_072;
            case ANTHROPIC -> 200_000;
            case MISTRAL, AZURE_OPENAI, PERPLEXITY, MOONSHOT -> 128_000;
            case DEEPSEEK -> 64_000;
            case XAI -> 256_000;
            case GOOGLE_GEMINI -> 1_000_000;
            default -> null;
        };
    }

    /** The local servers check no key, but the OpenAI-compatible client sends one. */
    @Override
    public String defaultApiKey() {
        return switch (this) {
            case LM_STUDIO -> "lm-studio";
            case OLLAMA -> "ollama";
            default -> null;
        };
    }


    /**
     * Holder for the shared parameter lists. An enum constant cannot read a
     * static field of its own enum — the constants are built first — so the
     * lists live in a nested class the constructors may reference.
     */
    private static final class SpeechParams {
        /**
         * The knobs the OpenAI-compatible transcription endpoint understands.
         * Every provider that speaks it shares this list.
         */
        static final List<AdditionalParamSpec> TRANSCRIPTION = List.of(
                AdditionalParamSpec.text("language", "Language",
                        "ISO-639-1 code of the spoken language (de, en, fr). Leave empty to let "
                                + "the model detect it — naming it is faster and more accurate.",
                        LlmConfigType.SPEECH_TO_TEXT),
                AdditionalParamSpec.text("prompt", "Prompt",
                        "Context that steers spelling, e.g. product or people names that occur "
                                + "in the recordings.",
                        LlmConfigType.SPEECH_TO_TEXT),
                AdditionalParamSpec.select("stream", "Stream the transcript",
                        List.of("auto", "off"),
                        "'auto' asks the endpoint to send the text as it forms — models that "
                                + "cannot simply answer in one piece, and callers see no "
                                + "difference. 'off' is for a server that rejects fields it does "
                                + "not know.",
                        LlmConfigType.SPEECH_TO_TEXT),
                AdditionalParamSpec.select("response_format", "Response Format",
                        List.of("json", "verbose_json", "text", "srt", "vtt"),
                        "How the endpoint answers. Leave empty for 'json', which every model "
                                + "takes. 'verbose_json' adds language and duration, and "
                                + "'srt'/'vtt' return subtitles — whisper-1 only; the "
                                + "gpt-4o transcribe models refuse them.",
                        LlmConfigType.SPEECH_TO_TEXT));

        /**
         * The knobs the OpenAI-compatible speech endpoint ({@code /v1/audio/speech}) understands, as
         * the speech model and the gateway read them. {@code response_format} shares its key with the
         * transcription one; each applies to its own config type.
         */
        static final List<AdditionalParamSpec> SPEECH = List.of(
                AdditionalParamSpec.text("voice", "Voice",
                        "The voice that speaks, e.g. nova or alloy (the default). A compatible server "
                                + "names its own voices.",
                        LlmConfigType.TEXT_TO_SPEECH),
                AdditionalParamSpec.text("instructions", "Instructions",
                        "The speaking style, e.g. 'calm and warm'. Leave empty for the model's own.",
                        LlmConfigType.TEXT_TO_SPEECH),
                AdditionalParamSpec.number("speed", "Speed",
                        "How fast it speaks; 1 is normal. Leave empty for the model's default.",
                        LlmConfigType.TEXT_TO_SPEECH),
                AdditionalParamSpec.select("response_format", "Response Format",
                        List.of("mp3", "opus", "aac", "flac", "wav", "pcm"),
                        "The audio format. Leave empty for 'mp3', which every browser plays.",
                        LlmConfigType.TEXT_TO_SPEECH));

        /**
         * What AssemblyAI's transcription reads of a config: only the language. It takes no prompt and
         * answers in one JSON shape, so the other OpenAI-compatible knobs do not apply.
         */
        static final List<AdditionalParamSpec> ASSEMBLYAI_TRANSCRIPTION = List.of(
                AdditionalParamSpec.text("language", "Language",
                        "Language code of the speech (de, en, en_uk). Leave empty to let AssemblyAI "
                                + "detect it (the sync model universal-3-6-pro then just steers toward none) — "
                                + "on short utterances naming it is more reliable.",
                        LlmConfigType.SPEECH_TO_TEXT));

        /**
         * What AssemblyAI's speech reads of a config: the voice, the language and the format. Its speed
         * is fixed and it takes no style instructions.
         */
        static final List<AdditionalParamSpec> ASSEMBLYAI_SPEECH = List.of(
                AdditionalParamSpec.text("voice", "Voice",
                        "The voice that speaks, e.g. aai-magdalena (German) or aai-kyla (English). "
                                + "Leave empty for the language's default voice.",
                        LlmConfigType.TEXT_TO_SPEECH),
                AdditionalParamSpec.text("language", "Language",
                        "The language's English name, e.g. german. Leave empty for the voice's own "
                                + "language, else English; naming it makes numbers and dates read right.",
                        LlmConfigType.TEXT_TO_SPEECH),
                AdditionalParamSpec.select("response_format", "Response Format",
                        List.of("mp3", "wav"),
                        "The audio format. Leave empty for 'mp3', which every browser plays.",
                        LlmConfigType.TEXT_TO_SPEECH));

        /** AssemblyAI's transcription and speech knobs. */
        static final List<AdditionalParamSpec> ASSEMBLYAI =
                Stream.concat(ASSEMBLYAI_TRANSCRIPTION.stream(), ASSEMBLYAI_SPEECH.stream()).toList();

        /** Both: for the providers that transcribe and speak. */
        static final List<AdditionalParamSpec> TRANSCRIPTION_AND_SPEECH =
                Stream.concat(TRANSCRIPTION.stream(), SPEECH.stream()).toList();

        private SpeechParams() {
        }
    }

    /**
     * The reasoning knob every OpenAI-compatible chat endpoint spells the
     * same way: {@code reasoning_effort}. Which levels a server accepts
     * differs — OpenAI's GPT-5 line takes the whole ladder, Groq and xAI a
     * part of it. Local servers ignore a field they do not know; OpenAI
     * rejects it on a model that does not reason, so the chat model sends it
     * there only with its reasoning models. One shared list serves them all.
     */
    private static final class ReasoningParams {
        static final List<AdditionalParamSpec> CHAT = List.of(
                AdditionalParamSpec.select("reasoning_effort", "Reasoning effort",
                        List.of("none", "minimal", "low", "medium", "high", "xhigh"),
                        "How hard a reasoning model thinks before it answers — more effort, "
                                + "slower and better. Which levels the endpoint takes depends on "
                                + "the model. Local servers ignore it; OpenAI only gets it with a "
                                + "reasoning model (gpt-5, o-series), since it rejects it "
                                + "elsewhere. Leave at 'default' to omit.",
                        LlmConfigType.CHAT));

        /** For the providers that also transcribe and speak: the chat knob and the speech ones. */
        static final List<AdditionalParamSpec> CHAT_AND_SPEECH =
                Stream.concat(CHAT.stream(), SpeechParams.TRANSCRIPTION_AND_SPEECH.stream()).toList();

        /**
         * OpenAI itself: the chat model speaks the Responses API there, which can
         * also summarise the reasoning for the chat.
         */
        static final List<AdditionalParamSpec> OPENAI = Stream.of(
                CHAT.stream(),
                Stream.of(AdditionalParamSpec.select("reasoning_summary", "Reasoning summary",
                        List.of("auto", "concise", "detailed", "none"),
                        "A readable summary of what a reasoning model thought, shown in the chat. "
                                + "OpenAI hands summaries only to verified organizations — set "
                                + "'none' if every call is refused. Leave at 'default' for 'auto'.",
                        LlmConfigType.CHAT)),
                SpeechParams.TRANSCRIPTION_AND_SPEECH.stream()).flatMap(s -> s).toList();

        private ReasoningParams() {
        }
    }
}
