package ai.mindconnect.agent.api.service.stream;

import java.time.Duration;
import java.util.Map;
import java.util.Optional;

import ai.mindconnect.agent.session.domain.TurnStatus;
import ai.mindconnect.agent.api.service.dto.InterruptionJson;
import ai.mindconnect.agent.session.view.TurnEventView;

/**
 * One frame of a turn as a client reads it on the wire: a type, and of the
 * other fields those that type uses, filled from {@link TurnEventView}.
 *
 * <p>The field names are the contract with clients; a frame that needs
 * something new reuses a field before the record grows.
 */
public record TurnFrame(String type, String text,
                        String callId, String toolName,
                        Map<String, Object> arguments, String result,
                        Long durationMs,
                        String verdict, String reason,
                        String taskId, String agentName, Integer depth,
                        String error, String subSessionId,
                        TurnFrame inner,
                        Long inputTokens, Long outputTokens,
                        Integer roundCap, InterruptionJson interruption, String interruptionId) {

    /**
     * The view as the frame a client reads. {@code depth} is 1 for a sub-agent: every one is shown
     * one level below the turn.
     */
    public static TurnFrame from(TurnEventView view) {
        return switch (view) {
            case TurnEventView.AskingLlm asking -> askingLlm();
            case TurnEventView.TextDelta delta -> token(delta.text());
            case TurnEventView.Thinking thinking -> thinking(thinking.text());
            case TurnEventView.ToolCallStarted call ->
                    toolCallStarted(call.callId(), call.toolName(), call.arguments());
            case TurnEventView.ToolCallResult result -> toolCallResult(result);
            case TurnEventView.ToolCallFailed failed -> toolCallFailed(failed);
            case TurnEventView.InterruptionRequested asked -> interruptionRequested(InterruptionJson.of(asked));
            case TurnEventView.InterruptionResolved resolved ->
                    interruptionResolved(resolved.interruptionId(), resolved.resolution().name());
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

    /** A tool call began; the frame of its end carries the same {@code callId}. */
    private static TurnFrame toolCallStarted(String callId, String toolName, Map<String, Object> arguments) {
        return new TurnFrame("tool_call_started", null, callId, toolName, arguments, null, null, null, null, null,
                null, null, null, null, null, null, null, null, null, null);
    }

    private static TurnFrame toolCallResult(TurnEventView.ToolCallResult ended) {
        return new TurnFrame("tool_call_result", null, ended.callId(), ended.toolName(), null, ended.result(),
                millis(ended.duration()), null, null, null, null, null, null, null, null, null, null, null, null, null);
    }

    private static TurnFrame toolCallFailed(TurnEventView.ToolCallFailed failed) {
        return new TurnFrame("tool_call_failed", null, failed.callId(), failed.toolName(), null, null,
                millis(failed.duration()), null, null, null, null, null, failed.error(), null, null, null, null, null,
                null, null);
    }

    /** {@code null} for a call whose time nobody measured, such as one that never ran. */
    private static Long millis(Optional<Duration> duration) {
        return duration.map(Duration::toMillis).orElse(null);
    }

    private static TurnFrame turnUsage(long inputTokens, long outputTokens) {
        return new TurnFrame("turn_usage", null, null, null, null, null, null, null, null, null, null, null, null,
                null, null, inputTokens, outputTokens, null, null, null);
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
                done.roundCap().orElse(null), null, null);
    }

    /**
     * The turn was cancelled: a {@code done} frame whose {@code verdict} is {@code CANCELLED}, as the
     * verdict of every other end says how the turn ended. It has no {@code reason}: there is nothing to
     * say beyond the verdict.
     */
    private static TurnFrame cancelled() {
        return new TurnFrame("done", null, null, null, null, null, null, TurnStatus.CANCELLED.name(), null, null,
                null, null, null, null, null, null, null, null, null, null);
    }

    /** The turn broke off; {@code text} says why. */
    public static TurnFrame error(String message) {
        return of("error", message);
    }

    /**
     * A tool call asks a person and waits for the answer: {@code interruption} is the question as
     * {@code GET /api/sessions/{id}/interruptions} lists it — its {@code id}, which the answer
     * names, its {@code kind} and {@code details}, and the session and turn that wait, a
     * sub-agent's when one asks, possibly one running in the background.
     */
    private static TurnFrame interruptionRequested(InterruptionJson interruption) {
        return new TurnFrame("interruption_requested", null, null, null, null, null, null, null, null, null, null,
                null, null, null, null, null, null, null, interruption, null);
    }

    /**
     * A question no longer waits, so a client takes its card away: {@code interruptionId} is the
     * question's id, {@code verdict} how it was settled — {@code APPROVED} or {@code REJECTED} for
     * an approval, {@code TIMED_OUT} when nobody answered within the time limit, {@code ANSWERED}
     * for a reply in words, which the call's result frame carries.
     */
    private static TurnFrame interruptionResolved(String interruptionId, String resolution) {
        return new TurnFrame("interruption_resolved", null, null, null, null, null, null, resolution, null, null,
                null, null, null, null, null, null, null, null, null, interruptionId);
    }

    /**
     * A message of the user entered the running turn, shown as the user's message in the chat:
     * {@code text} is what it said, {@code taskId} its id, as with the other ids a frame carries.
     */
    private static TurnFrame steered(String messageId, String text) {
        return new TurnFrame("steered", text, null, null, null, null, null, null, null, messageId, null, null, null,
                null, null, null, null, null, null, null);
    }

    private static TurnFrame subAgentStarted(String taskId, String agentName, int depth, String subSessionId) {
        return new TurnFrame("sub_agent_started", "", null, null, null, null, null, null, null, taskId, agentName,
                depth, null, subSessionId, null, null, null, null, null, null);
    }

    /** What a sub-agent's turn reports, under the task it runs as. */
    private static TurnFrame subAgentEvent(String taskId, TurnFrame inner) {
        return new TurnFrame("sub_agent_event", null, null, null, null, null, null, null, null, taskId, null, null,
                null, null, inner, null, null, null, null, null);
    }

    private static TurnFrame subAgentDone(String taskId, String agentName, String subSessionId, String text) {
        return new TurnFrame("sub_agent_done", text, null, null, null, null, null, null, null, taskId, agentName,
                null, null, subSessionId, null, null, null, null, null, null);
    }

    private static TurnFrame of(String type, String text) {
        return new TurnFrame(type, text, null, null, null, null, null, null, null, null, null, null, null, null, null,
                null, null, null, null, null);
    }
}
