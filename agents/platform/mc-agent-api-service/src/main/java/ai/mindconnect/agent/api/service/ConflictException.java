package ai.mindconnect.agent.api.service;

import ai.mindconnect.agent.api.service.ApiError;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.session.domain.AnswerDelivery;

/** A request the REST API answers with {@code 409 Conflict}; nothing was changed. */
public class ConflictException extends RuntimeException {

    private final ApiError.Code code;

    public ConflictException(ApiError.Code code, String message) {
        super(message);
        this.code = code;
    }

    /**
     * What became of {@code answer}, unless it was refused for being of another kind than its question:
     * a reply in words to an approval, or a decision on a question in words. That question stays open.
     *
     * @return {@code delivery}: the turns that took the answer, or the answer under
     *         {@link AnswerDelivery#notDelivered()} because nothing waits under its id
     * @throws ConflictException {@link ApiError.Code#WRONG_KIND} where the question is of the other kind
     */
    public static AnswerDelivery requireRightKind(AnswerDelivery delivery, InterruptionAnswer answer) {
        if (!delivery.notDelivered().isEmpty()
                && delivery.notDelivered().getFirst().reason() == AnswerDelivery.NotDelivered.Reason.WRONG_KIND) {
            throw new ConflictException(ApiError.Code.WRONG_KIND, answer.decidesApproval()
                    ? "Call " + answer.interruptionId() + " asks for a reply in words, not for a decision"
                    : "Call " + answer.interruptionId() + " asks for a decision, not for a reply in words");
        }
        return delivery;
    }

    public ApiError.Code code() {
        return code;
    }
}
