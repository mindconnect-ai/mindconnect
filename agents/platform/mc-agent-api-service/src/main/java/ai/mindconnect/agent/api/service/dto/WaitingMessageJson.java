package ai.mindconnect.agent.api.service.dto;

import java.time.Instant;

import ai.mindconnect.agent.session.domain.WaitingMessage;

/**
 * A message said in a session that no turn has taken up yet, as the REST API lists it.
 *
 * @param id     what it is taken back by
 * @param kind   {@code STEERING}: taken into the running turn before the model is asked again;
 *               {@code FOLLOW_UP}: a turn of its own once the running one has ended
 * @param turnId the turn a steering message is for, or the follow-up's own turn
 * @param text   its text parts, one after the other
 */
public record WaitingMessageJson(String id, String kind, String turnId, String text, Instant createdAt) {

    public static WaitingMessageJson of(WaitingMessage message) {
        return new WaitingMessageJson(message.id(), message.kind().name(), message.turnId().value(), message.text(),
                message.createdAt());
    }
}
