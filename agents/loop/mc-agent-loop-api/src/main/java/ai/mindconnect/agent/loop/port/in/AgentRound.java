package ai.mindconnect.agent.loop.port.in;

import java.util.List;
import java.util.function.BooleanSupplier;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.RoundOutcome;
import ai.mindconnect.agent.loop.domain.ToolChoice;
import ai.mindconnect.agent.loop.domain.TurnHistory;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.port.out.TurnEventListener;

/**
 * One turn of the agent loop's crank — one call, one round.
 *
 * <p>Who turns the rounds is {@link AgentLoop}, one level up. Here stands only
 * what ONE round does; everything between two rounds — persisting, publishing,
 * cancelling, steering, counting — belongs there.
 *
 * <p>A round holds no state: everything it needs to know is in the message
 * list that comes in — {@link TurnHistory} reads it, turn-locally. That is
 * why the caller may do whatever it wants between rounds: persist, stream,
 * compact old tool results, cancel. One rule binds the caller: <b>shorten
 * yes, remove only when no call is open</b> — openness is derived, so a
 * removed TOOL_RESULT re-opens a finished call and the tool would run again.
 */
public interface AgentRound {

    /**
     * One round over the FULL history. The tool calls are read turn-locally
     * ({@link TurnHistory#currentTurn}), the model call gets everything — old calls
     * stay visible as context, only never executed again.
     *
     * <p>Returns what the round produced, unpersisted; the caller turns again
     * while {@link RoundOutcome.Outcome#continues()}.
     *
     * @param turnId    identifies the whole turn (the user's request)
     * @param turnEventListener    where the model call reports the answer it is receiving
     * @param toolChoice which of the tools on offer a model call of this round may call;
     *                   {@link ToolChoice#NONE} for the last call of a turn at its round cap
     * @param cancelRequested whether the turn was told to stop, as it stands when asked: a round reads it
     *                   before it starts anything, since {@link #cancel} only reaches what is in flight
     */
    RoundOutcome execute(TurnId turnId, SessionId sessionId, List<TurnMessage> history,
                         TurnEventListener turnEventListener, ToolChoice toolChoice, BooleanSupplier cancelRequested);

    /**
     * Stops what a round of {@code turnId} has in flight — the model call,
     * the tools it started. An {@link #execute} underway returns with what it
     * has; whether another round follows is the loop's decision, not this
     * one's.
     */
    void cancel(TurnId turnId);

    /** The turn is over without waiting for anything: what its rounds kept for it may go. */
    default void turnEnded(TurnId turnId) {
    }

    /** The calls of the turn that wait for someone outside; none when every open call waits for a tool. */
    default List<Interruption> waitingInterruptions(TurnId turnId) {
        return List.of();
    }

    /**
     * Hands the answer to the call that waits for it, so the next round finds
     * its result.
     *
     * @throws IllegalArgumentException when no call waits under the answer's id
     */
    default void answer(InterruptionAnswer answer) {
        throw new IllegalArgumentException("No call " + answer.interruptionId() + " is waiting for an answer");
    }
}
