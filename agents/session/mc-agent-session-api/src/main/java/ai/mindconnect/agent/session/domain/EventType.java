package ai.mindconnect.agent.session.domain;

import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.StreamEvent;
import ai.mindconnect.agent.loop.domain.TurnFailure;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnInterruptionEvent;
import ai.mindconnect.agent.loop.domain.TurnMessageConverter;
import ai.mindconnect.agent.loop.domain.TurnOutcome;
import ai.mindconnect.agent.loop.domain.TurnStreamEvent;

/**
 * One kind of {@link TurnEvent}: its name, and how the values of an
 * event are read back as its typed form — the other way, an event writes
 * itself ({@link StreamEvent#toDetails()}). The runtime's own kinds are the
 * constants here; a plugin keeps the constants of its kinds itself —
 * whoever knows the plugin reads its events with them, and nothing has to
 * be registered.
 *
 * @param <T> the typed form of an event of this kind
 */
public record EventType<T extends StreamEvent>(String kind, Function<Map<String, Object>, T> reader) {

    public static final EventType<TurnStreamEvent.AskingLlm> ASKING_LLM = new EventType<>("asking_llm",
            details -> new TurnStreamEvent.AskingLlm());

    public static final EventType<TurnStreamEvent.ToolCallStarted> TOOL_CALL_STARTED =
            new EventType<>("tool_call_started", details -> new TurnStreamEvent.ToolCallStarted(
                    text(details, "callId"), text(details, "toolName"), map(details, "arguments")));

    public static final EventType<TurnStreamEvent.ToolCallResult> TOOL_CALL_RESULT =
            new EventType<>("tool_call_result", details -> new TurnStreamEvent.ToolCallResult(
                    text(details, "callId"), text(details, "toolName"), text(details, "result"),
                    duration(details)));

    public static final EventType<TurnStreamEvent.ToolCallFailed> TOOL_CALL_FAILED =
            new EventType<>("tool_call_failed", details -> new TurnStreamEvent.ToolCallFailed(
                    text(details, "callId"), text(details, "toolName"), text(details, "error"),
                    duration(details)));

    public static final EventType<TurnStreamEvent.MessageWritten> MESSAGE_WRITTEN = new EventType<>("message",
            details -> new TurnStreamEvent.MessageWritten(
                    new TurnMessageConverter().fromJson(map(details, "message"))));

    public static final EventType<TurnStreamEvent.TurnUsage> TURN_USAGE = new EventType<>("turn_usage",
            details -> new TurnStreamEvent.TurnUsage(number(details, "inputTokens"), number(details, "outputTokens"),
                    number(details, "cachedInputTokens"), number(details, "reasoningTokens")));

    public static final EventType<TurnInterruptionEvent.ApprovalRequested> APPROVAL_REQUESTED =
            new EventType<>("approval_requested", details -> new TurnInterruptionEvent.ApprovalRequested(
                    interruptionId(details), text(details, "toolName"),
                    map(details, "arguments"),
                    sessionId(details, "originSessionId"), turnId(details, "turnId"),
                    flag(details, "forSession")));

    public static final EventType<TurnInterruptionEvent.InputRequested> INPUT_REQUESTED =
            new EventType<>("input_requested", details -> new TurnInterruptionEvent.InputRequested(
                    interruptionId(details), text(details, "interruptionKind"),
                    text(details, "toolName"), map(details, "details")));

    public static final EventType<SessionStreamEvent.Waiting> WAITING = new EventType<>("waiting",
            details -> new SessionStreamEvent.Waiting());

    public static final EventType<SessionStreamEvent.Resumed> RESUMED = new EventType<>("resumed",
            details -> new SessionStreamEvent.Resumed());

    public static final EventType<SessionStreamEvent.ApprovalResolved> APPROVAL_RESOLVED =
            new EventType<>("approval_resolved", details -> new SessionStreamEvent.ApprovalResolved(
                    interruptionId(details), sessionId(details, "originSessionId"),
                    turnId(details, "turnId"),
                    SessionStreamEvent.ApprovalResolved.Resolution.valueOf(text(details, "resolution"))));

    public static final EventType<SessionStreamEvent.Done> DONE = new EventType<>("done",
            details -> new SessionStreamEvent.Done(status(details), text(details, "text"),
                    incompleteReason(details), details.get("roundCap") instanceof Number cap
                            ? Optional.of(cap.intValue()) : Optional.empty()));

    /** The kind {@code error}: a turn that failed. */
    public static final EventType<SessionStreamEvent.Failed> FAILED = new EventType<>("error",
            details -> new SessionStreamEvent.Failed(new TurnFailure(failureKind(details), text(details, "message"))));

    /** The kind {@code cancelled}: a turn that was cancelled. */
    public static final EventType<SessionStreamEvent.Cancelled> CANCELLED = new EventType<>("cancelled",
            details -> new SessionStreamEvent.Cancelled(text(details, "message")));

    public static final EventType<SessionStreamEvent.Steered> STEERED = new EventType<>("steered",
            details -> new SessionStreamEvent.Steered(text(details, "messageId"), text(details, "text")));

    public static final EventType<SessionStreamEvent.SubAgentStarted> SUB_AGENT_STARTED =
            new EventType<>("sub_agent_started",
                    details -> new SessionStreamEvent.SubAgentStarted(text(details, "agentName"),
                            Optional.ofNullable(text(details, "origin"))));

    public static final EventType<SessionStreamEvent.SubAgentDone> SUB_AGENT_DONE =
            new EventType<>("sub_agent_done", details -> new SessionStreamEvent.SubAgentDone(
                    text(details, "agentName"),
                    // Told without a status before a failed sub-agent was told of too.
                    status(details),
                    // Told under finalText before the key followed the component's name.
                    details.containsKey("text") ? text(details, "text") : text(details, "finalText"),
                    text(details, "error")));

    /**
     * The runtime's own kinds: the loop's, then what the runtime adds. Not the loop's text and
     * thinking pieces, which are told as a {@link TurnDelta}.
     */
    public static final List<EventType<?>> TYPES = List.of(ASKING_LLM, TOOL_CALL_STARTED,
            TOOL_CALL_RESULT, TOOL_CALL_FAILED, MESSAGE_WRITTEN, TURN_USAGE, APPROVAL_REQUESTED, INPUT_REQUESTED,
            WAITING, RESUMED, APPROVAL_RESOLVED, DONE, FAILED, CANCELLED, STEERED, SUB_AGENT_STARTED, SUB_AGENT_DONE);

    T read(Map<String, Object> details) {
        return reader.apply(details);
    }

    private static String text(Map<String, Object> details, String key) {
        return details.get(key) instanceof String text ? text : null;
    }

    private static boolean flag(Map<String, Object> details, String key) {
        if (details.get(key) instanceof Boolean flag) {
            return flag;
        }
        throw new IllegalArgumentException("The event has no " + key + ": " + details);
    }

    private static SessionId sessionId(Map<String, Object> details, String key) {
        return details.get(key) instanceof String id ? SessionId.of(id) : null;
    }

    private static TurnId turnId(Map<String, Object> details, String key) {
        return details.get(key) instanceof String id ? TurnId.of(id) : null;
    }

    /**
     * The id of the interruption an event is about, under {@code callId}; an event an older version
     * wrote may carry it under {@code requestId} alone.
     */
    private static String interruptionId(Map<String, Object> details) {
        String callId = text(details, "callId");
        return callId != null ? callId : text(details, "requestId");
    }

    private static Optional<Duration> duration(Map<String, Object> details) {
        return details.get("durationMs") instanceof Number millis
                ? Optional.of(Duration.ofMillis(millis.longValue())) : Optional.empty();
    }

    private static long number(Map<String, Object> details, String key) {
        return details.get(key) instanceof Number number ? number.longValue() : 0;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> map(Map<String, Object> details, String key) {
        return details.get(key) instanceof Map<?, ?> map ? (Map<String, Object>) map : Map.of();
    }

    /** The reason as the loop names it; empty where none is kept, or one this version does not know. */
    private static Optional<TurnOutcome.IncompleteReason> incompleteReason(Map<String, Object> details) {
        String stored = text(details, "incompleteReason");
        return Arrays.stream(TurnOutcome.IncompleteReason.values())
                .filter(reason -> reason.name().equals(stored))
                .findFirst();
    }

    /** The kind as the failure names it; {@code OTHER} where none is kept, or one this version does not know. */
    private static TurnFailure.Kind failureKind(Map<String, Object> details) {
        String stored = text(details, "failureKind");
        return Arrays.stream(TurnFailure.Kind.values())
                .filter(kind -> kind.name().equals(stored))
                .findFirst().orElse(TurnFailure.Kind.OTHER);
    }

    private static TurnStatus status(Map<String, Object> details) {
        return details.get("status") instanceof String status ? TurnStatus.valueOf(status) : TurnStatus.COMPLETED;
    }
}
