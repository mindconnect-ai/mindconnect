package ai.mindconnect.agent.loop.port.out;

import java.util.Optional;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolCallState;
import ai.mindconnect.agent.loop.domain.TurnId;

/**
 * Runs the tool calls a round hands it. Nothing of a call comes back through here: whoever runs
 * the call tells a {@link ToolCallListener} what it asks and what it ends with, the listener
 * keeps both among the messages of the turn, and the round reads them there. An executor
 * remembers no call — how one stands is in the messages ({@link ToolCallState}).
 *
 * <p>{@link #execute} may run the call before it returns, or only start it — as a task of a
 * queue, say, which lets one round start several calls at once and hold no thread while they
 * run. A call that was started and of which the messages say nothing since is under way or gone:
 * {@link #lost} tells which.
 */
public interface AgentRoundToolExecutor {

    /**
     * Runs the call, or lets it go on: handed a call when it is made, and again when what it
     * asked has its answer.
     *
     * <p><b>Must be idempotent per call.</b> The round writes a TOOL_DISPATCHED marker before each
     * time it hands a call on, but marker and start cannot be atomic across a crash — only
     * idempotency here keeps a non-repeatable tool from running twice.
     *
     * @param state    how the call goes on, as the round read it from the turn's messages: it runs,
     *                 or ends with what the state says. An executor whose calls run elsewhere reads
     *                 it again where they run
     * @param listener keeps what the call asks and ends with among the messages the round reads.
     *                 An executor whose calls run elsewhere tells the listener it has there
     */
    void execute(TurnId turnId, SessionId sessionId, ToolCall call, ToolCallState.GoesOn state,
                 ToolCallListener listener);

    /**
     * Why a call that was started will never tell how it ended — its execution is gone, and the
     * round closes the call saying so; empty while the call is under way. Asked only for a call the
     * messages say nothing of since it was handed on: no question, no result.
     */
    Optional<String> lost(String callId);

    /**
     * Tells the executions started for {@code turnId} to stop. Their calls
     * stay open in the conversation; the turn that asked for them is over.
     */
    void cancel(TurnId turnId);
}
