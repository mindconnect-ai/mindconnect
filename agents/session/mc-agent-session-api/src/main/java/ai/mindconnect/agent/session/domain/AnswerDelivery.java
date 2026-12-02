package ai.mindconnect.agent.session.domain;

import java.util.List;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.TurnId;

/**
 * What became of answers given to a session tree with
 * {@link ai.mindconnect.agent.session.port.in.TurnService#answer(ai.mindconnect.agent.SessionId, List)}.
 *
 * @param turns        the turns a caller follows from here, each once: the session's turn that has
 *                     not ended where it took the answers, else each turn that was answered — a
 *                     sub-agent's in the background. Empty when nothing was delivered
 * @param notDelivered the answers nothing in the session tree waited for — answered meanwhile, by
 *                     someone else or the approval time limit, never asked, or a second answer to
 *                     the same question in one call — in the order they were given
 */
public record AnswerDelivery(List<TurnId> turns, List<InterruptionAnswer> notDelivered) {

    public AnswerDelivery {
        turns = List.copyOf(turns);
        notDelivered = List.copyOf(notDelivered);
    }
}
