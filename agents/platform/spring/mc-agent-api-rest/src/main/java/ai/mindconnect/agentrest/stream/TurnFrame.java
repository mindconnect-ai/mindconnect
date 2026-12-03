package ai.mindconnect.agentrest.stream;

import java.util.Map;

import ai.mindconnect.agent.session.domain.TurnStatus;
import ai.mindconnect.agent.session.view.TurnEventView;

/**
 * One frame of a turn as a client reads it on the wire: a type, and of the
 * other fields those that type uses, filled from {@link TurnEventView}.
 *
 * <p>The field names are the contract with clients; a frame that needs
 * something new reuses a field before the record grows.
 */
public record TurnFrame(String type, String text, String toolName,
                        Map<String, Object> arguments, String result,
                        Long durationMs,
                        String reviewerName, String verdict,
                        String reason, Boolean blocked,
                        String taskId, String agentName, Integer depth,
                        String error, String subSessionId,
                        TurnFrame inner,
                        Long inputTokens, Long outputTokens,
                        String turnId, Integer roundCap, Boolean forSession) {

    /**
     * The view as the frame a client reads. {@code durationMs} is 0 for a tool call that ended and
     * {@code depth} 1 for a sub-agent: clients read both, and the runtime measures neither.
     */
    public static TurnFrame from(TurnEventView view) {
        return switch (view) {
            case TurnEventView.AskingLlm asking -> askingLlm();
            case TurnEventView.TextDelta delta -> token(delta.text());
            case TurnEventView.Thinking thinking -> thinking(thinking.text());
            case TurnEventView.ToolCallStarted call -> toolCallStarted(call.toolName(), call.arguments());
            case TurnEventView.ToolCallResult result -> toolCallResult(result.toolName(), result.result(), 0);
            case TurnEventView.ToolCallFailed failed -> toolCallFailed(failed.toolName(), failed.error(), 0);
            case TurnEventView.ApprovalRequested asked -> approvalRequested(asked.interruptionId(),
                    asked.toolName(), asked.arguments(), asked.originSessionId(), asked.turnId(), asked.forSession());
            case TurnEventView.ApprovalResolved resolved -> approvalResolved(resolved.interruptionId(),
                    resolved.interruptionId(), resolved.originSessionId(), resolved.turnId(),
                    resolved.resolution().name());
            case TurnEventView.TurnUsage usage -> turnUsage(usage.inputTokens(), usage.outputTokens());
            case TurnEventView.Done done -> done(done);
            case TurnEventView.Failed failed -> error(failed.message());
            case TurnEventView.Cancelled cancelled -> cancelled();
            case TurnEventView.Steered steered -> steered(steered.messageId(), steered.text());
            case TurnEventView.SubAgentStarted started ->
                    subAgentStarted(started.taskId(), started.agentName(), 1, started.subSessionId().value());
            case TurnEventView.SubAgentDone ended ->
                    subAgentDone(ended.taskId(), ended.agentName(), ended.subSessionId().value(), ended.text());
            case TurnEventView.SubAgentEvent wrapped -> subAgentEvent(wrapped.taskId(), from(wrapped.inner()));
        };
    }

    /** The model is asked. */
    private static TurnFrame askingLlm() {
        return of("asking_llm", null);
    }

    private static TurnFrame token(String text) {
        return of("token", text);
    }

    private static TurnFrame thinking(String text) {
        return of("thinking", text);
    }

    private static TurnFrame toolCallStarted(String toolName, Map<String, Object> arguments) {
        return new TurnFrame("tool_call_started", null, toolName, arguments, null, null, null, null, null,
                null, null, null, null, null, null, null, null, null, null, null, null);
    }

    private static TurnFrame toolCallResult(String toolName, String result, long durationMs) {
        return new TurnFrame("tool_call_result", null, toolName, null, result, durationMs, null, null, null,
                null, null, null, null, null, null, null, null, null, null, null, null);
    }

    private static TurnFrame toolCallFailed(String toolName, String error, long durationMs) {
        return new TurnFrame("tool_call_failed", null, toolName, null, null, durationMs, null, null, null,
                null, null, null, null, error, null, null, null, null, null, null, null);
    }

    private static TurnFrame turnUsage(long inputTokens, long outputTokens) {
        return new TurnFrame("turn_usage", null, null, null, null, null, null, null, null, null, null, null,
                null, null, null, null, inputTokens, outputTokens, null, null, null);
    }

    /**
     * The turn came to its end: {@code verdict} is how — {@code COMPLETED}, {@code INCOMPLETE}; a
     * cancelled turn's frame is {@link #cancelled()}, with the verdict {@code CANCELLED} —,
     * {@code reason} why an incomplete one stopped ({@code MAX_OUTPUT_TOKENS}, {@code MAX_ROUNDS}),
     * {@code roundCap} the round cap a completed turn answered at, {@code text} its answer, empty
     * for a turn that ended without one. The answer is on every {@code done} frame, whether or not
     * the client heard it being written: what a frame carries does not depend on how the stream was asked for.
     */
    private static TurnFrame done(TurnEventView.Done done) {
        return new TurnFrame("done", done.text(), null, null, null, null, null, done.status().name(),
                done.incompleteReason().map(Enum::name).orElse(null), null, null, null, null, null, null, null, null,
                null, null, done.roundCap().orElse(null), null);
    }

    /**
     * The turn was cancelled: a {@code done} frame whose {@code verdict} is {@code CANCELLED}, as the
     * verdict of every other end says how the turn ended. It has no {@code reason}: there is nothing to
     * say beyond the verdict.
     */
    private static TurnFrame cancelled() {
        return new TurnFrame("done", null, null, null, null, null, null, TurnStatus.CANCELLED.name(), null, null,
                null, null, null, null, null, null, null, null, null, null, null);
    }

    /** The turn broke off; {@code text} says why. */
    public static TurnFrame error(String message) {
        return of("error", message);
    }

    /**
     * A tool call waits for an approval. The ids ride the generic fields:
     * {@code text} is the call's id, {@code taskId} and {@code error} the
     * request's — the same id —, {@code subSessionId} the session the call was
     * made in; {@code turnId} is the turn that waits — a sub-agent's when one
     * asks, possibly one running in the background — which the answer resumes;
     * {@code forSession} whether "allow for this session" may answer it.
     */
    private static TurnFrame approvalRequested(String callId, String toolName, Map<String, Object> arguments,
                                              String originSessionId, String turnId, boolean forSession) {
        return new TurnFrame("approval_requested", callId, toolName, arguments, null, null, null, null, null,
                null, callId, null, null, callId, originSessionId, null, null, null, turnId, null, forSession);
    }

    /**
     * An approval no longer waits, so a client takes its card away: the ids
     * as on {@link #approvalRequested}, {@code verdict} how it was settled —
     * {@code APPROVED}, {@code REJECTED}, or {@code TIMED_OUT} when nobody
     * answered within the time limit.
     */
    private static TurnFrame approvalResolved(String requestId, String callId, String originSessionId,
                                             String turnId, String resolution) {
        return new TurnFrame("approval_resolved", callId, null, null, null, null, null, resolution, null,
                null, requestId, null, null, requestId, originSessionId, null, null, null, turnId, null, null);
    }

    /**
     * A message of the user entered the running turn, shown as the user's message in the chat:
     * {@code text} is what it said, {@code taskId} its id, as with the other ids a frame carries.
     */
    private static TurnFrame steered(String messageId, String text) {
        return new TurnFrame("steered", text, null, null, null, null, null, null, null, null, messageId,
                null, null, null, null, null, null, null, null, null, null);
    }

    private static TurnFrame subAgentStarted(String taskId, String agentName, int depth, String subSessionId) {
        return new TurnFrame("sub_agent_started", "", null, null, null, null, null, null, null, null, taskId,
                agentName, depth, null, subSessionId, null, null, null, null, null, null);
    }

    /** What a sub-agent's turn reports, under the task it runs as. */
    private static TurnFrame subAgentEvent(String taskId, TurnFrame inner) {
        return new TurnFrame("sub_agent_event", null, null, null, null, null, null, null, null, null, taskId,
                null, null, null, null, inner, null, null, null, null, null);
    }

    private static TurnFrame subAgentDone(String taskId, String agentName, String subSessionId, String text) {
        return new TurnFrame("sub_agent_done", text, null, null, null, null, null, null, null, null,
                taskId, agentName, null, null, subSessionId, null, null, null, null, null, null);
    }

    private static TurnFrame of(String type, String text) {
        return new TurnFrame(type, text, null, null, null, null, null, null, null, null, null, null, null,
                null, null, null, null, null, null, null, null);
    }
}
