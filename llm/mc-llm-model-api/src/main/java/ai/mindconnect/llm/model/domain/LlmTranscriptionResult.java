package ai.mindconnect.llm.model.domain;

import java.util.function.Consumer;

/**
 * What a speech-to-text model heard. Only {@link #text} is guaranteed —
 * language, duration and token counts are reported by some models and
 * endpoints and left empty by others.
 *
 * @param text            the transcript
 * @param language        the language the model detected, or {@code null}
 * @param durationSeconds length of the recording, or {@code null}
 * @param inputTokens     tokens billed for the audio, 0 when not reported
 * @param outputTokens    tokens billed for the transcript, 0 when not reported
 * @param confidence      how sure the model is that the transcript is what was said, from 0 to 1;
 *                        {@code null} where the provider tells nothing about it. Each adapter maps what
 *                        its provider gives — a probability of no speech, log probabilities — to this
 *                        one number, so it compares across the models of one adapter, roughly
 */
public record LlmTranscriptionResult(
        String text,
        String language,
        Double durationSeconds,
        int inputTokens,
        int outputTokens,
        Double confidence
) {
    /** Just a transcript — what an endpoint returning plain text gives. */
    public static LlmTranscriptionResult of(String text) {
        return new LlmTranscriptionResult(text, null, null, 0, 0, null);
    }

    public LlmTranscriptionResult withConfidence(Double confidence) {
        return new LlmTranscriptionResult(text, language, durationSeconds, inputTokens, outputTokens, confidence);
    }

    /** Hands the whole text to {@code onDelta} in one piece, for a model that does not stream; returns this result. */
    public LlmTranscriptionResult deliveredTo(Consumer<String> onDelta) {
        if (onDelta != null && text != null && !text.isEmpty()) {
            onDelta.accept(text);
        }
        return this;
    }
}
