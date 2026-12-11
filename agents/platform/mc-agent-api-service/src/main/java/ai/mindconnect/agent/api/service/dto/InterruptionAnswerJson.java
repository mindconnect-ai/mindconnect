package ai.mindconnect.agent.api.service.dto;

import ai.mindconnect.agent.loop.domain.InterruptionAnswer;

/**
 * The answer to a question a tool call asks, as a client sends it: a decision on a
 * {@code tool_approval}, or a reply in words to every other kind — never both.
 *
 * @param approved whether the call may run; set for a decision, absent for a reply in words
 * @param remember with {@code approved}: the tool is not asked about again in the session
 * @param note     with a rejection: what the model reads beside the refusal
 * @param text     the reply in words, which becomes the call's result
 */
public record InterruptionAnswerJson(Boolean approved, Boolean remember, String note, String text) {

    /**
     * The answer to the interruption of that id.
     *
     * @throws IllegalArgumentException if the body is neither a decision nor a reply in words, or both
     */
    public InterruptionAnswer answerTo(String interruptionId) {
        if ((approved == null) == (text == null)) {
            throw new IllegalArgumentException("An answer is a decision on an approval (approved, with remember "
                    + "or note) or a reply in words (text)");
        }
        if (approved == null) {
            return InterruptionAnswer.text(interruptionId, text);
        }
        if (!approved) {
            return InterruptionAnswer.reject(interruptionId, note);
        }
        return Boolean.TRUE.equals(remember) ? InterruptionAnswer.approveForSession(interruptionId)
                : InterruptionAnswer.approve(interruptionId);
    }
}
