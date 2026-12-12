package ai.mindconnect.agent.voice;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.session.domain.AnswerDelivery;
import ai.mindconnect.agent.session.port.in.TurnListener;
import ai.mindconnect.agent.session.port.in.TurnService;
import ai.mindconnect.llm.gateway.domain.LlmTranscriptionGatewayRequest;

import java.util.List;

/**
 * What the caller said to a voice turn: recorded audio, typed text, or {@code text} as the answer to what
 * {@code waitingTurn} waits for, which the turn hears as it goes on instead of starting one.
 */
record VoiceInput(byte[] audio, String filename, String contentType, String text, TurnId waitingTurn,
                  InterruptionAnswer answer) {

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

    /** What was said: the typed text, or the recording transcribed with the speech-to-text config. */
    String transcribed(VoiceContext context, String language) {
        if (text != null) return text;
        var request = new LlmTranscriptionGatewayRequest(context.config().speechToTextConfig(), audio, filename,
                contentType, language, null);
        return context.transcription().transcribe(request).text();
    }

    /**
     * Hands the answer to what waits in the session, {@code listener} hearing the waiting turn from before
     * it goes on; whether the answer reached a question that still waited.
     */
    boolean deliver(TurnService turnService, SessionId sessionId, TurnListener listener) {
        turnService.listen(waitingTurn, listener);
        AnswerDelivery delivery = turnService.submitResume(sessionId, List.of(answer));
        return delivery.notDelivered().isEmpty() && !delivery.turns().isEmpty();
    }
}
