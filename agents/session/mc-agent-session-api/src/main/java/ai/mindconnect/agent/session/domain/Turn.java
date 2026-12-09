package ai.mindconnect.agent.session.domain;

import ai.mindconnect.agent.SessionId;

import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.TurnFailedException;
import ai.mindconnect.agent.loop.domain.TurnFailure;
import ai.mindconnect.agent.loop.domain.TurnHistory;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnNotCompletedException;
import ai.mindconnect.agent.loop.domain.TurnOutcome;
import ai.mindconnect.agent.loop.domain.Usage;

/**
 * A turn as it stands — data, not a handle: whoever wants to follow it asks
 * the runtime again by {@link #id} or subscribes to its events.
 *
 * @param parentId      the turn that called this one as a sub-agent; empty
 *                      for a turn a caller submitted
 * @param agent         the agent as the turn runs it, resolved when the turn
 *                      was accepted and kept: a definition changed meanwhile
 *                      does not change a turn underway. Its model settings
 *                      are the ones the turn uses — request, session and
 *                      agent laid over each other
 * @param interruptions  what the turn has to ask before it can go on — its
 *                      own and those of the sub-agent turns under it, each
 *                      call with what it asked last. Listed the moment a call
 *                      asks, also while the turn still works; complete once
 *                      the status is {@link TurnStatus#INTERRUPTED}
 * @param outcome       how the turn ended; empty until it has come to an outcome, and for a
 *                      turn that failed. The turn a stop event carries ({@link TurnEvent#stopOf})
 *                      while it waits for an answer has one too: what it asks, with what it used so far
 * @param failure       why the turn failed; empty unless its status is {@link TurnStatus#FAILED}
 */
public record Turn(
        TurnId id,
        Optional<TurnId> parentId,
        SessionId sessionId,
        AgentDefinition agent,
        TurnStatus status,
        List<Interruption> interruptions,
        Optional<TurnOutcome> outcome,
        Optional<TurnFailure> failure
) {

    public Turn {
        interruptions = List.copyOf(interruptions);
    }

    /**
     * Whether the turn stands still until someone answers what it asked: nothing of it works any
     * more, and its interruption list says all it asks.
     */
    public boolean waitsForAnswer() {
        return status == TurnStatus.INTERRUPTED;
    }

    /**
     * The turn's answer; empty for a turn that has none — one that runs, waits, failed or ended
     * without completing — as {@code SessionStreamEvent.Done#text()} is for its end.
     */
    public String text() {
        return outcome.map(TurnOutcome::text).orElse("");
    }

    /**
     * This turn, known to have ended with an answer — what a caller that only wants the answer reads
     * it as, before {@link #text()}.
     *
     * @throws TurnFailedException       for a turn that failed; its failure says what went wrong
     * @throws TurnNotCompletedException for a turn that waits for an answer, reached a limit or was
     *                                   cancelled; its outcome says which and lists what the turn asks
     */
    public Turn answered() {
        if (failure.isPresent()) {
            throw new TurnFailedException(failure.get(), null);
        }
        if (status == TurnStatus.INTERRUPTED) {

        }
        if (status != TurnStatus.COMPLETED) {
            // A turn read from the queue keeps no outcome while it waits, nor when cancelled during a model call.
            throw new TurnNotCompletedException(outcome.orElseGet(() -> waitsForAnswer()
                    ? TurnOutcome.waiting(interruptions.stream().map(Interruption::id).collect(Collectors.toUnmodifiableSet()),
                            interruptions, Usage.ZERO, 0)
                    : TurnOutcome.cancelled(Usage.ZERO, 0)));
        }
        return this;
    }

    /**
     * The answer of a turn asked for a typed one ({@link TurnRequest#answerAs}), as a value of
     * {@code type}.
     *
     * @throws TurnFailedException       as {@link #answered()} does, and of kind
     *                                   {@link TurnFailure.Kind#ANSWER_NOT_GIVEN} when the turn ended
     *                                   without an answer that fits, the reminder notwithstanding
     * @throws TurnNotCompletedException as {@link #answered()} does
     */
    public <T> T answer(Class<T> type) {
        return TurnHistory.answer(answered().outcome.flatMap(TurnOutcome::answer).orElseThrow(), id, type);
    }

    /**
     * Whether nothing of the turn works any more: it is over, or every call of it — and of the
     * sub-agent turns it waits for — has ended or asks, so it needs somebody to act before it can
     * end. A turn one call of which asks while another still runs does not stand still: it lists
     * the question already, and stands still once the other call has ended or asks too.
     */
    public boolean standsStill() {
        return status.isFinal() || waitsForAnswer();
    }
}
