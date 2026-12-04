package ai.mindconnect.agent.loop.port.out;

import java.util.List;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolResult;
import ai.mindconnect.agent.loop.domain.TurnId;

/**
 * Executes tool calls — asynchronously. {@link #execute} only starts and
 * returns immediately, {@link #result} collects when it is done. That is what
 * lets one round dispatch several calls at once instead of awaiting them one
 * after another — and what lets a queue-backed implementation run them as
 * child tasks.
 *
 * <p>An executor hands each call's result to the round ({@link #result}), which writes it into
 * the journal. One whose calls write their own messages — a session's, where a call's task
 * stores its result and what it asks — hands none: {@link #result} reads
 * {@link ToolResult.Running} until the journal holds the call's result, which the round finds
 * there, and {@link ToolResult.Lost} for a call that ended without writing one. Such an executor
 * lists no {@link #waitingInterruptions} and takes no {@link #answer}: what its calls ask is
 * answered where their messages are kept.
 *
 * <p>Progress reporting is the implementation's business: it knows turnId
 * and callId and can publish on the request's channel. The round hands
 * nothing through — a sink it passed along would belong to a round that is
 * long over when the tool finishes.
 */
public interface AgentRoundToolExecutor {

    /**
     * Starts the execution and returns immediately.
     *
     * <p><b>Must be idempotent per callId.</b> The round records a
     * TOOL_DISPATCHED marker, but marker and start cannot be atomic across a
     * crash — only idempotency here keeps a non-repeatable tool from running
     * twice.
     */
    void execute(TurnId turnId, SessionId sessionId, ToolCall call);

    /** The state of a started execution. */
    ToolResult result(SessionId sessionId, String callId);

    /**
     * Tells the executions started for {@code turnId} to stop. Their calls
     * stay open in the conversation; the turn that asked for them is over.
     */
    void cancel(TurnId turnId);

    /** The turn is over without waiting for anything: what was kept for it may go. */
    default void turnEnded(TurnId turnId) {
    }

    /**
     * The calls started for {@code turnId} that wait for someone outside —
     * a tool that asked instead of answering, a call that needs approval
     * first. They read as running until answered.
     */
    default List<Interruption> waitingInterruptions(TurnId turnId) {
        return List.of();
    }

    /**
     * The answer to a call that waits: an approval runs it or refuses it, any
     * other answer is its result.
     *
     * @throws IllegalArgumentException when no call waits under the answer's id, or the answer is
     *                                  of another kind than what the call asks
     *                                  ({@link InterruptionAnswer#decidesApproval()}); the call
     *                                  waits on
     */
    default void answer(InterruptionAnswer answer) {
        throw new IllegalArgumentException("No call " + answer.interruptionId() + " is waiting for an answer");
    }
}
