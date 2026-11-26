package ai.mindconnect.agent.loop.service;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;

import ai.mindconnect.agent.loop.domain.ToolCalls;
import ai.mindconnect.agent.loop.domain.ToolResult;
import ai.mindconnect.agent.loop.port.out.AgentRoundToolExecutor;

/**
 * Holds back the tool calls someone has to allow first, and hands every other
 * call straight to the executor it wraps. A held call reads as running, so the
 * turn ends waiting for tools; the caller asks a person about each
 * {@linkplain #pending() pending} call, {@linkplain #approve approves} or
 * {@linkplain #deny denies} it, and resumes the turn. A denied call becomes a
 * failed result that says why, which the model reads like any other.
 */
public final class GatedToolExecutor implements AgentRoundToolExecutor {

    private final AgentRoundToolExecutor delegate;
    private final Predicate<ToolCalls.Call> needsApproval;
    private final Map<String, Held> held = new ConcurrentHashMap<>();
    private final Map<String, ToolResult> denied = new ConcurrentHashMap<>();

    /** A call held back, with the turn it was made in, so approving it runs it there. */
    private record Held(String requestId, String sessionId, ToolCalls.Call call) { }

    public GatedToolExecutor(AgentRoundToolExecutor delegate, Predicate<ToolCalls.Call> needsApproval) {
        this.delegate = delegate;
        this.needsApproval = needsApproval;
    }

    /** The calls waiting for someone to allow or refuse them, in no particular order. */
    public List<ToolCalls.Call> pending() {
        return held.values().stream().map(Held::call).toList();
    }

    /** Runs the held call through the wrapped executor; its result is there when the turn resumes. */
    public void approve(String callId) {
        Held call = take(callId);
        delegate.execute(call.requestId(), call.sessionId(), call.call());
    }

    /** Refuses the held call: the model reads that it was denied, and why. */
    public void deny(String callId, String reason) {
        take(callId);
        denied.put(callId, ToolResult.failed("Denied by the user: " + reason));
    }

    @Override
    public void execute(String requestId, String sessionId, ToolCalls.Call call) {
        if (needsApproval.test(call)) {
            held.put(call.callId(), new Held(requestId, sessionId, call));
        } else {
            delegate.execute(requestId, sessionId, call);
        }
    }

    @Override
    public ToolResult result(String sessionId, String callId) {
        if (held.containsKey(callId)) return new ToolResult.Running();
        ToolResult refused = denied.remove(callId);
        return refused != null ? refused : delegate.result(sessionId, callId);
    }

    @Override
    public void cancel(String requestId) {
        held.values().removeIf(call -> call.requestId().equals(requestId));
        delegate.cancel(requestId);
    }

    private Held take(String callId) {
        Held call = held.remove(callId);
        if (call == null) throw new IllegalArgumentException("No call " + callId + " is waiting for approval");
        return call;
    }
}
