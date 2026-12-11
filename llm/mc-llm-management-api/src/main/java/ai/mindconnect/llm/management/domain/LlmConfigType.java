package ai.mindconnect.llm.management.domain;

/**
 * What a config's model does. One {@link LlmConfig} shape serves all types —
 * the type decides which settings apply (sampling knobs are chat-only), which
 * port reaches the model, and what a "test" means (chat turn vs text → vector
 * vs audio → text vs text → audio).
 */
public enum LlmConfigType {
    /** Conversational / completion model — the default. */
    CHAT("Chat"),
    /** Embedding model: turns text into vectors (vector stores, semantic search). */
    EMBEDDING("Embedding"),
    /**
     * Speech-to-text model: turns recorded audio into text (Whisper and the
     * OpenAI-compatible transcription endpoint). Reached through
     * {@code LlmTranscriptionGateway}; sampling settings
     * and the context window do not apply.
     */
    SPEECH_TO_TEXT("Speech to text"),
    /**
     * Text-to-speech model: turns text into spoken audio (OpenAI's
     * {@code tts-1} and {@code gpt-4o-mini-tts}, and servers that speak the
     * same endpoint). Reached through {@code LlmSpeechGateway}; sampling
     * settings and the context window do not apply.
     */
    TEXT_TO_SPEECH("Text to speech");

    private final String label;

    LlmConfigType(String label) {
        this.label = label;
    }

    /** Short display name for UIs. */
    public String label() {
        return label;
    }
}
