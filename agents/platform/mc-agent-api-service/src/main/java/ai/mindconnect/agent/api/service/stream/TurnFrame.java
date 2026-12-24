package ai.mindconnect.agent.api.service.stream;

import java.time.Duration;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

import ai.mindconnect.agent.session.domain.TurnStatus;
import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.session.view.TurnEventView;

/**
 * One event of a turn as a client reads it on the wire: a type, and of the
 * other fields those that type uses, filled from {@link TurnEventView}. The field names are the contract with
 * clients. A value the runtime keeps as an enum is written as its name in lower snake case, as every enum of the
 * REST API.
 */
public record TurnFrame(String type, String text,
                        String callId, String toolName,
                        Map<String, Object> arguments, String result,
                        Long durationMillis,
                        String status, String incompleteReason,
                        String taskId, String agentName, String messageId,
                        String error, String code, String subSessionId,
                        TurnFrame event,
                        Long inputTokens, Long outputTokens,
                        Integer roundCap, Interruption interruption, String interruptionId,
                        String kind, Map<String, Object> details) implements StreamEvent {

    /** The code of an {@code error} frame, as the REST API's refusals name a failure of the server. */
    public static final String FAILED = "failed";

    /** The view as the frame a client reads. */
    public static TurnFrame from(TurnEventView view) {
        return switch (view) {
            case TurnEventView.AskingLlm asking -> new Fields("asking_llm").frame();
            case TurnEventView.TextDelta delta -> new Fields("token").text(delta.text()).frame();
            case TurnEventView.Thinking thinking -> new Fields("thinking").text(thinking.text()).frame();
            case TurnEventView.ToolCallStarted call -> toolCallStarted(call);
            case TurnEventView.ToolCallResult result -> toolCallResult(result);
            case TurnEventView.ToolCallFailed failed -> toolCallFailed(failed);
            case TurnEventView.InterruptionRequested asked -> interruptionRequested(asked.interruption());
            case TurnEventView.InterruptionResolved resolved ->
                    interruptionResolved(resolved.interruptionId(), wire(resolved.resolution()));
            case TurnEventView.TurnUsage usage -> turnUsage(usage.inputTokens(), usage.outputTokens());
            case TurnEventView.Done done -> done(done);
            case TurnEventView.Failed failed -> error(failed.message());
            case TurnEventView.Cancelled cancelled -> cancelled();
            case TurnEventView.Steered steered -> steered(steered.messageId(), steered.text());
            case TurnEventView.SubAgentStarted started -> subAgentStarted(started);
            case TurnEventView.SubAgentDone ended -> subAgentDone(ended);
            case TurnEventView.SubAgentEvent wrapped -> subAgentEvent(wrapped.taskId(), from(wrapped.inner()));
            case TurnEventView.PluginEvent told -> pluginEvent(told);
        };
    }

    /** A tool call began; the frame of its end carries the same {@code callId}. */
    private static TurnFrame toolCallStarted(TurnEventView.ToolCallStarted call) {
        Fields fields = new Fields("tool_call_started");
        fields.callId = call.callId();
        fields.toolName = call.toolName();
        fields.arguments = call.arguments();
        return fields.frame();
    }

    private static TurnFrame toolCallResult(TurnEventView.ToolCallResult ended) {
        Fields fields = new Fields("tool_call_result");
        fields.callId = ended.callId();
        fields.toolName = ended.toolName();
        fields.result = ended.result();
        fields.durationMillis = millis(ended.duration());
        return fields.frame();
    }

    private static TurnFrame toolCallFailed(TurnEventView.ToolCallFailed failed) {
        Fields fields = new Fields("tool_call_failed");
        fields.callId = failed.callId();
        fields.toolName = failed.toolName();
        fields.durationMillis = millis(failed.duration());
        fields.error = failed.error();
        return fields.frame();
    }

    /** {@code null} for a call whose time nobody measured, such as one that never ran. */
    private static Long millis(Optional<Duration> duration) {
        return duration.map(Duration::toMillis).orElse(null);
    }

    private static TurnFrame turnUsage(long inputTokens, long outputTokens) {
        Fields fields = new Fields("turn_usage");
        fields.inputTokens = inputTokens;
        fields.outputTokens = outputTokens;
        return fields.frame();
    }

    /**
     * The turn came to its end: {@code status} is how — {@code completed}, {@code incomplete}; a
     * cancelled turn's frame is {@link #cancelled()}, with the status {@code cancelled} —,
     * {@code incompleteReason} why an incomplete one stopped ({@code max_output_tokens}, {@code max_rounds}),
     * {@code roundCap} the round cap a completed turn answered at, {@code text} its answer, empty
     * for a turn that ended without one. The answer is on every {@code done} frame, whether or not
     * the client heard it being written: what a frame carries does not depend on how the stream was asked for.
     */
    private static TurnFrame done(TurnEventView.Done done) {
        Fields fields = new Fields("done").text(done.text());
        fields.status = wire(done.status());
        fields.incompleteReason = done.incompleteReason().map(TurnFrame::wire).orElse(null);
        fields.roundCap = done.roundCap().orElse(null);
        return fields.frame();
    }

    /**
     * The turn was cancelled: a {@code done} frame whose {@code status} is {@code cancelled}, as the
     * status of every other end says how the turn ended. It has no {@code incompleteReason}: there is
     * nothing to say beyond the status.
     */
    private static TurnFrame cancelled() {
        Fields fields = new Fields("done");
        fields.status = wire(TurnStatus.CANCELLED);
        return fields.frame();
    }

    /** The turn broke off: {@code error} says why, {@code code} is {@link #FAILED}, as a REST refusal names it. */
    public static TurnFrame error(String message) {
        Fields fields = new Fields("error");
        fields.error = message;
        fields.code = FAILED;
        return fields.frame();
    }

    /**
     * A tool call asks a person and waits for the answer: {@code interruption} is the question as
     * {@code GET /api/sessions/{id}/interruptions} lists it — its {@code id}, which the answer names, its call,
     * its {@code kind} and {@code details}, and the session and turn that wait, a sub-agent's when one asks,
     * possibly one running in the background.
     */
    private static TurnFrame interruptionRequested(Interruption interruption) {
        Fields fields = new Fields("interruption_requested");
        fields.interruption = interruption;
        return fields.frame();
    }

    /**
     * A question no longer waits, so a client takes its card away: {@code interruptionId} is the
     * question's id, {@code status} how it was settled — {@code approved} or {@code rejected} for
     * an approval, {@code timed_out} when nobody answered within the time limit, {@code answered}
     * for a reply in words, which the call's result frame carries.
     */
    private static TurnFrame interruptionResolved(String interruptionId, String resolution) {
        Fields fields = new Fields("interruption_resolved");
        fields.status = resolution;
        fields.interruptionId = interruptionId;
        return fields.frame();
    }

    /**
     * A message of the user entered the running turn, shown as the user's message in the chat:
     * {@code text} is what it said, {@code messageId} the message's id.
     */
    private static TurnFrame steered(String messageId, String text) {
        Fields fields = new Fields("steered").text(text);
        fields.messageId = messageId;
        return fields.frame();
    }

    private static TurnFrame subAgentStarted(TurnEventView.SubAgentStarted started) {
        Fields fields = new Fields("sub_agent_started").text("");
        fields.taskId = started.taskId();
        fields.agentName = started.agentName();
        fields.subSessionId = started.subSessionId().value();
        return fields.frame();
    }

    /**
     * An event a plugin defines. Its kind is a field and not the frame's type, so no plugin's event reads as
     * one of the runtime's.
     */
    private static TurnFrame pluginEvent(TurnEventView.PluginEvent told) {
        Fields fields = new Fields("plugin_event");
        fields.kind = told.kind();
        fields.details = told.details();
        return fields.frame();
    }

    /** What a sub-agent's turn reports, under the task it runs as. */
    private static TurnFrame subAgentEvent(String taskId, TurnFrame event) {
        Fields fields = new Fields("sub_agent_event");
        fields.taskId = taskId;
        fields.event = event;
        return fields.frame();
    }

    /**
     * A sub-agent is over, however it ended: {@code status} says how — {@code completed}, {@code incomplete},
     * {@code cancelled} or {@code failed} —, {@code text} is its answer, {@code error} why a failed one broke off.
     */
    private static TurnFrame subAgentDone(TurnEventView.SubAgentDone ended) {
        Fields fields = new Fields("sub_agent_done").text(ended.text());
        fields.status = wire(ended.status());
        fields.taskId = ended.taskId();
        fields.agentName = ended.agentName();
        fields.error = ended.error();
        fields.subSessionId = ended.subSessionId().value();
        return fields.frame();
    }

    /** An enum value as the REST API writes every one. */
    private static String wire(Enum<?> value) {
        return value.name().toLowerCase(Locale.ROOT);
    }

    /** The fields of one frame while it is put together, every one absent until it is set. */
    private static final class Fields {

        private final String type;
        private String text;
        private String callId;
        private String toolName;
        private Map<String, Object> arguments;
        private String result;
        private Long durationMillis;
        private String status;
        private String incompleteReason;
        private String taskId;
        private String agentName;
        private String messageId;
        private String error;
        private String code;
        private String subSessionId;
        private TurnFrame event;
        private Long inputTokens;
        private Long outputTokens;
        private Integer roundCap;
        private Interruption interruption;
        private String interruptionId;
        private String kind;
        private Map<String, Object> details;

        Fields(String type) {
            this.type = type;
        }

        Fields text(String text) {
            this.text = text;
            return this;
        }

        TurnFrame frame() {
            return new TurnFrame(type, text, callId, toolName, arguments, result, durationMillis, status,
                    incompleteReason, taskId, agentName, messageId, error, code, subSessionId, event, inputTokens,
                    outputTokens, roundCap, interruption, interruptionId, kind, details);
        }
    }
}
