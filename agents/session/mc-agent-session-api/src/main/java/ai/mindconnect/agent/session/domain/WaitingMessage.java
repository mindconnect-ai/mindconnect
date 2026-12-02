package ai.mindconnect.agent.session.domain;

import java.time.Instant;
import java.util.List;
import java.util.stream.Collectors;

import ai.mindconnect.agent.loop.domain.ContentPart;
import ai.mindconnect.agent.loop.domain.TurnId;

/**
 * A message said in a session that no turn has taken up yet: a steering message for a turn
 * underway, or a follow-up that waits for its turn.
 *
 * @param id      what it is withdrawn by; a follow-up's is the id of its turn
 * @param turnId  the turn a steering message is for, or the follow-up's own turn
 * @param content what was said — text, and images or documents beside it
 */
public record WaitingMessage(String id, Kind kind, TurnId turnId, List<ContentPart> content, Instant createdAt) {

    public WaitingMessage {
        content = List.copyOf(content);
    }

    /** The text parts of the message, one after the other. */
    public String text() {
        return content.stream().filter(ContentPart.Text.class::isInstance)
                .map(part -> ((ContentPart.Text) part).text()).collect(Collectors.joining("\n"));
    }

    /** What a waiting message becomes once it is taken up. */
    public enum Kind {

        /** Taken into its turn between two rounds, before the model is asked again. */
        STEERING,

        /** A turn of its own, run when the turns before it in the session have ended. */
        FOLLOW_UP
    }
}
