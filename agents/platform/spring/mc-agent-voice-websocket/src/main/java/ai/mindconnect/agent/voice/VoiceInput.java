package ai.mindconnect.agent.voice;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.session.domain.AnswerDelivery;
import ai.mindconnect.agent.session.port.in.SessionHandle;
import ai.mindconnect.agent.session.port.in.TurnHandle;
import ai.mindconnect.agent.session.port.in.TurnListener;
import ai.mindconnect.llm.gateway.domain.LlmTranscriptionGatewayRequest;
import ai.mindconnect.llm.model.domain.LlmTranscriptionResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * What the caller said to a voice turn: recorded audio, typed text, or {@code text} as the answer to what
 * {@code waitingTurn} waits for, which the turn hears as it goes on instead of starting one.
 */
record VoiceInput(byte[] audio, String filename, String contentType, String text, TurnId waitingTurn,
                  InterruptionAnswer answer) {

    private static final Logger log = LoggerFactory.getLogger(VoiceInput.class);

    static VoiceInput ofAudio(byte[] audio, String format) {
        String extension = format == null || format.isBlank() ? "webm" : format;
        return new VoiceInput(audio, "speech." + extension, "audio/" + extension, null, null, null);
    }

    static VoiceInput ofText(String text) {
        return new VoiceInput(null, null, null, text, null, null);
    }

    static VoiceInput ofAnswer(String said, TurnId waitingTurn, InterruptionAnswer answer) {
        return new VoiceInput(null, null, null, said, waitingTurn, answer);
    }

    /**
     * What was said: the typed text, or the recording transcribed with {@code speechToTextConfig}. A
     * transcript the model is less sure of than {@link VoiceConfig#minConfidence()} — words it made up out
     * of noise — is nothing heard: empty.
     */
    String transcribed(VoiceContext context, SessionId sessionId, String turnLabel, String language,
                       String speechToTextConfig) {
        if (text != null) return text;
        var request = new LlmTranscriptionGatewayRequest(speechToTextConfig, audio, filename,
                contentType, language, null);
        long startedAt = System.nanoTime();
        LlmTranscriptionResult result;
        try {
            result = context.transcription().transcribe(request);
        } catch (RuntimeException e) {
            log.warn("Voice conversation in session {} turn {}: speech-to-text '{}' failed after {} ms on {} bytes"
                            + " of {}: {}", sessionId, turnLabel, speechToTextConfig, millisSince(startedAt),
                    audio.length, contentType, e.toString());
            throw e;
        }
        long millis = millisSince(startedAt);
        Double confidence = result.confidence();
        int characters = result.text() == null ? 0 : result.text().strip().length();
        String shownConfidence = confidence == null ? "none" : String.format(Locale.ROOT, "%.2f", confidence);
        if (confidence != null && confidence < context.config().minConfidence()) {
            log.info("Voice conversation in session {} turn {}: transcript discarded, confidence {} below {}"
                            + " ({} characters, {} bytes of {}, speech-to-text {} ms)", sessionId, turnLabel,
                    shownConfidence, context.config().minConfidence(), characters, audio.length, contentType, millis);
            return "";
        }
        log.info("Voice conversation in session {} turn {}: transcript taken, confidence {} ({} characters, {} bytes"
                        + " of {}, speech-to-text {} ms)", sessionId, turnLabel, shownConfidence, characters,
                audio.length, contentType, millis);
        return result.text();
    }

    private static long millisSince(long startedAt) {
        return (System.nanoTime() - startedAt) / 1_000_000;
    }

    /**
     * Hands the answer to what waits in the session, {@code listener} hearing the waiting turn from before
     * it goes on.
     *
     * @return the waiting turn, where the answer reached a question that still waited in it; empty where it
     *         reached nothing, and where the session no longer knows the turn, which is then not answered
     */
    Optional<TurnHandle> deliver(SessionHandle session, TurnListener listener) {
        Optional<TurnHandle> waiting = session.findTurn(waitingTurn);
        if (waiting.isEmpty()) return Optional.empty();
        waiting.get().listen(listener);
        AnswerDelivery delivery = session.submitResume(List.of(answer));
        return delivery.notDelivered().isEmpty() && !delivery.turns().isEmpty() ? waiting : Optional.empty();
    }
}
