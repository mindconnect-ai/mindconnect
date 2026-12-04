package ai.mindconnect.agentrest.dto;

import java.util.List;

import ai.mindconnect.agent.loop.domain.TurnId;

/**
 * What became of an answer to a question a tool call asks, as the REST API says it.
 *
 * @param delivered whether the call has the answer and goes on with it
 * @param turns     the turns that took the answer and go on because of it — also those an approval
 *                  for the session covered beside it; empty when it was not delivered
 * @param reason    why it was not delivered; {@code null} when it was
 */
public record AnswerDeliveryJson(boolean delivered, List<String> turns, Reason reason) {

    /** Why an answer was not delivered. */
    public enum Reason {
        /**
         * Nothing waits under that id: somebody answered first, the approval time limit rejected the
         * call, its turn has ended, or no such call asked.
         */
        NOT_OPEN,
        /**
         * The question is of another kind than the answer — a reply in words to an approval, a
         * decision to a question — and stays open.
         */
        WRONG_KIND
    }

    public static AnswerDeliveryJson delivered(List<TurnId> turns) {
        return new AnswerDeliveryJson(true, turns.stream().map(TurnId::value).toList(), null);
    }

    public static AnswerDeliveryJson notDelivered(Reason reason) {
        return new AnswerDeliveryJson(false, List.of(), reason);
    }
}
