package ai.mindconnect.agent.api.service.session;

import java.util.LinkedHashMap;
import java.util.Map;

import ai.mindconnect.agent.loop.domain.InterruptionAnswer;

/**
 * The JSON body of {@code POST /api/sessions/{id}/interruptions/{interruptionId}/answer}: a decision on a tool
 * approval — {@code approved}, with {@code remember} where the approval holds beyond this call — or a reply in
 * words, {@code text}. Without {@code remember} nothing is remembered.
 */
public record AnswerInterruptionRequest(Boolean approved, Remember remember, String text) {

    /** How long an approval holds beyond its call: for the rest of the {@link #SESSION}. */
    public enum Remember {
        SESSION
    }

    /**
     * The answer to {@code interruptionId}.
     *
     * @throws IllegalArgumentException for a body that is neither a decision nor a reply, or mixes both
     */
    public InterruptionAnswer toAnswer(String interruptionId) {
        Map<String, Object> answer = new LinkedHashMap<>();
        answer.put("approved", approved);
        answer.put("remember", remember == Remember.SESSION ? Boolean.TRUE : null);
        answer.put("text", text);
        return InterruptionAnswer.of(interruptionId, answer);
    }
}
