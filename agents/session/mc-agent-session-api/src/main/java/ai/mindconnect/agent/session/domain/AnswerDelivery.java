package ai.mindconnect.agent.session.domain;

import java.util.List;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.TurnId;

/**
 * What became of answers given to a turn or a session tree with
 * {@link ai.mindconnect.agent.session.port.in.TurnService#submitResume}.
 *
 * @param turns        the turns that took the answers and go on because of them, each once, in the
 *                     order they first took one, which the listener given with the answers hears:
 *                     the session's turn that has not ended where the question is one it waits for,
 *                     else the turn that asked — a sub-agent's in the background, also while a turn
 *                     of the session runs, which hears nothing of it. A turn that took only what an
 *                     approval for the session covered beside the answers is among them. Empty when
 *                     nothing was delivered
 * @param notDelivered those of the caller's answers that were not delivered, in the order they
 *                     were given: nothing in the session tree waited for them — answered
 *                     meanwhile, by someone else or the approval time limit, never asked, a second
 *                     answer to the same question in one call — or they are of another kind than
 *                     the question, as a reply in words to an approval. Only answers the caller
 *                     gave: what an approval for the session covers beside them is never listed
 */
public record AnswerDelivery(List<TurnId> turns, List<InterruptionAnswer> notDelivered) {

    public AnswerDelivery {
        turns = List.copyOf(turns);
        notDelivered = List.copyOf(notDelivered);
    }
}
