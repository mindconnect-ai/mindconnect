package ai.mindconnect.agent.loop.port.in;

import java.util.List;
import java.util.function.BooleanSupplier;

import ai.mindconnect.agent.loop.domain.RoundOutcome;
import ai.mindconnect.agent.loop.domain.ToolChoice;
import ai.mindconnect.agent.loop.domain.TurnHistory;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnMessage;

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
     * <p>A round that asks the model returns what the model said, unpersisted. A round that
     * advances the tool calls writes as it goes, into the turn's journal: the marker of a call
     * before the call is handed to the executor, and through the {@code ToolCallListener} what
     * the call asks and ends with — so each is kept the moment it happens, in that order. The
     * caller turns again while {@link RoundOutcome.Outcome#continues()}.
     *
     * @param turn       the turn the round belongs to: who it is, where it writes, who watches
     * @param history    the conversation as it stands when the round begins
     * @param toolChoice which of the tools on offer a model call of this round may call;
     *                   {@link ToolChoice#NONE} for the last call of a turn at its round cap
     * @param cancelRequested whether the turn was told to stop, as it stands when asked: a round reads it
     *                   before it starts anything, since {@link #cancel} only reaches what is in flight
     */
    RoundOutcome execute(TurnContext turn, List<TurnMessage> history, ToolChoice toolChoice,
                         BooleanSupplier cancelRequested);

    /**
     * Stops what a round of {@code turnId} has in flight — the model call,
     * the tools it started. An {@link #execute} underway returns with what it
     * has; whether another round follows is the loop's decision, not this
     * one's.
     */
    void cancel(TurnId turnId);
}
