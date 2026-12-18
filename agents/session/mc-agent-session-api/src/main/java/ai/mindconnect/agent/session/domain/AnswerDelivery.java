package ai.mindconnect.agent.session.domain;

import java.util.List;

import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.TurnId;

/**
 * What became of answers given to a turn or a session tree with
 * {@link ai.mindconnect.agent.session.port.in.TurnService#submitResume}.
 *
 * @param turns        the turns that took the answers and go on because of them, each once, in the
 *                     order they first took one:
 *                     the session's turn that has not ended where the question is one it waits for,
 *                     else the turn that asked — a sub-agent's in the background, also while a turn
 *                     of the session runs. A turn that took only what an
 *                     approval for the session covered beside the answers is among them. Empty when
 *                     nothing was delivered
 * @param notDelivered those of the caller's answers that were not delivered and why, in the order
 *                     they were given. Only answers the caller gave: what an approval for the
 *                     session covers beside them is never listed
 */
public record AnswerDelivery(List<TurnId> turns, List<NotDelivered> notDelivered) {

    public AnswerDelivery {
        turns = List.copyOf(turns);
        notDelivered = List.copyOf(notDelivered);
    }

    /** An answer the caller gave that was not delivered, and why. */
    public record NotDelivered(InterruptionAnswer answer, Reason reason) {

        /** Why an answer was not delivered. */
        public enum Reason {
            /**
             * Nothing open asks under the answer's id: answered first — by someone else, the
             * approval time limit, or an earlier answer of the same call — its turn has ended, or
             * no such call asked.
             */
            NOT_WAITING,
            /**
             * The question is open and stays open, but asks for another kind of answer: a reply in
             * words to an approval, a decision to a question.
             */
            WRONG_KIND
        }
    }
}
