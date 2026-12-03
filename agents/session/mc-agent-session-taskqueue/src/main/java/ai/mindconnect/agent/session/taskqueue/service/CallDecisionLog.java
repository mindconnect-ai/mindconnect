package ai.mindconnect.agent.session.taskqueue.service;

import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.TurnId;

/**
 * What a turn has decided about its tool calls that no task says: which were
 * refused and why, which are interrupted and wait for an answer, which got
 * their answer, and which sub-agent turn answers which call. It is the part
 * of a turn's progress that is neither in the conversation nor in the task
 * tree — and it is data, kept in the turn task's state, so it is still there
 * when the turn is woken on another worker.
 */
final class CallDecisionLog {

    private static final String KIND = "kind";
    private static final String INTERRUPTED = "interrupted";
    private static final String ANSWERED = "answered";
    private static final String REFUSED = "refused";
    private static final String CALL_ORDER = "callOrder";

    /** Call id to what was decided, in the order decided. */
    private final Map<String, Map<String, Object>> byCallId = new LinkedHashMap<>();

    /** The decisions as a turn task's state holds them; an empty state is no decisions. */
    @SuppressWarnings("unchecked")
    static CallDecisionLog fromState(Object state) {
        CallDecisionLog callDecisionLog = new CallDecisionLog();
        if (state instanceof Map<?, ?> stored) {
            stored.forEach((callId, decision) ->
                    callDecisionLog.byCallId.put((String) callId, new LinkedHashMap<>((Map<String, Object>) decision)));
        }
        return callDecisionLog;
    }

    Map<String, Object> toState() {
        return new LinkedHashMap<>(byCallId);
    }

    boolean knows(String callId) {
        return byCallId.containsKey(callId);
    }

    /**
     * The call cannot go on by itself: it waits for an answer from outside.
     *
     * @param callOrder the call's place among the calls of its turn, in the order the model made them
     */
    void interrupt(ToolCall call, String interruptionKind, Map<String, Object> details, int callOrder) {
        Map<String, Object> decision = new LinkedHashMap<>();
        decision.put(KIND, INTERRUPTED);
        decision.put(CALL_ORDER, callOrder);
        decision.put("interruptionKind", interruptionKind);
        decision.put("toolName", call.toolName());
        decision.put("arguments", call.arguments());
        decision.put("tool", call.tool());
        decision.put("details", details);
        byCallId.put(call.callId(), decision);
    }

    boolean isInterrupted(String callId) {
        return decision(callId, INTERRUPTED).isPresent();
    }

    /** The interruption that waits under this id, to act on its answer; then it waits no longer. */
    Optional<Interruption> answered(String callId, TurnId turnId, SessionId sessionId) {
        Optional<Interruption> interruption = decision(callId, INTERRUPTED)
                .map(decision -> interruption(callId, decision, turnId, sessionId));
        interruption.ifPresent(found -> byCallId.remove(callId));
        return interruption;
    }

    /** The call does not run: {@code reason} is its failed result. */
    void refuse(String callId, String reason) {
        byCallId.put(callId, Map.of(KIND, REFUSED, "text", reason));
    }

    Optional<String> refusal(String callId) {
        return decision(callId, REFUSED).map(decision -> (String) decision.get("text"));
    }

    /** The answer from outside is the call's result. */
    void resultFromAnswer(String callId, String result) {
        byCallId.put(callId, Map.of(KIND, ANSWERED, "text", result));
    }

    Optional<String> resultFromAnswer(String callId) {
        return decision(callId, ANSWERED).map(decision -> (String) decision.get("text"));
    }

    /**
     * The calls that wait for an answer, as the interruptions the turn comes back with, in the order
     * the model made the calls: calls run side by side and come back asking in any order, which is
     * the order they are kept in. A decision kept without its place stands where it was decided.
     */
    List<Interruption> interruptions(TurnId turnId, SessionId sessionId) {
        return byCallId.entrySet().stream()
                .filter(decided -> INTERRUPTED.equals(decided.getValue().get(KIND)))
                .sorted(Comparator.comparingInt(decided ->
                        decided.getValue().get(CALL_ORDER) instanceof Number callOrder ? callOrder.intValue() : -1))
                .map(decided -> interruption(decided.getKey(), decided.getValue(), turnId, sessionId))
                .toList();
    }

    private Optional<Map<String, Object>> decision(String callId, String kind) {
        return Optional.ofNullable(byCallId.get(callId)).filter(decision -> kind.equals(decision.get(KIND)));
    }

    @SuppressWarnings("unchecked")
    private static Interruption interruption(String callId, Map<String, Object> decision, TurnId turnId,
                                             SessionId sessionId) {
        ToolCall call = new ToolCall(callId, (String) decision.get("toolName"),
                (Map<String, Object>) decision.get("arguments"), (String) decision.get("tool"));
        return new Interruption(turnId, sessionId, (String) decision.get("interruptionKind"), call,
                (Map<String, Object>) decision.get("details"));
    }
}
