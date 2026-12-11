package ai.mindconnect.agent.api.service.dto;

import java.util.List;

import ai.mindconnect.agent.loop.domain.TurnId;

/**
 * What became of an answer to a question a tool call asks, as the REST API says it.
 *
 * @param delivered whether the call has the answer and goes on with it; {@code false} when nothing
 *                  waits under that id: somebody answered first, the approval time limit rejected
 *                  the call, its turn has ended, or no such call asked
 * @param turns     the turns that took the answer and go on because of it — also those an approval
 *                  for the session covered beside it; empty when it was not delivered
 */
public record AnswerDeliveryJson(boolean delivered, List<String> turns) {

    public static AnswerDeliveryJson delivered(List<TurnId> turns) {
        return new AnswerDeliveryJson(true, turns.stream().map(TurnId::value).toList());
    }

    public static AnswerDeliveryJson notDelivered() {
        return new AnswerDeliveryJson(false, List.of());
    }
}
