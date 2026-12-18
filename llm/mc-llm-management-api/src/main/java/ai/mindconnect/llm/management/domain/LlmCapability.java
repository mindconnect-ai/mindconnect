package ai.mindconnect.llm.management.domain;

/**
 * What a chat model can take in and do, as declared on its {@link LlmConfig}
 * or, when the config declares nothing, taken from its provider's default
 * ({@link LlmModelProvider#defaultCapabilities()}). {@link #VISION} and
 * {@link #DOCUMENTS} decide whether an image or PDF reaches the model as content
 * or as a placeholder line. {@link #TOOL_CALLING} and {@link #AUDIO_INPUT} are
 * declarative: shown and readable through {@link LlmConfig#supports}, not acted on.
 *
 * <p>Only meaningful for {@link LlmConfigType#CHAT} configs; embedding models
 * have no input modalities to declare.
 */
public enum LlmCapability {
    /** The model can call tools (function calling). */
    TOOL_CALLING("Tool calling", "The model can call tools (function calling)"),
    /** The model reads images sent as message content. */
    VISION("Vision", "The model reads images (PNG, JPEG, WebP, GIF) sent with a message"),
    /** The model reads documents (PDF) sent as message content. */
    DOCUMENTS("Documents", "The model reads documents such as PDF sent with a message"),
    /** The model takes audio as message content. */
    AUDIO_INPUT("Audio input", "The model takes audio (speech) as message content");

    private final String label;
    private final String description;

    LlmCapability(String label, String description) {
        this.label = label;
        this.description = description;
    }

    /** Short display name for UIs. */
    public String label() {
        return label;
    }

    /** One line explaining the capability, for hints and detail views. */
    public String description() {
        return description;
    }
}
