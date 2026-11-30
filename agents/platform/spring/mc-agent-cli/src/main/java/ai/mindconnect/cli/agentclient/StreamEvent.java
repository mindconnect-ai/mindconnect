package ai.mindconnect.cli.agentclient;

import ai.mindconnect.agent.SessionId;

import java.util.Map;
import java.util.UUID;

public sealed interface StreamEvent
        permits StreamEvent.Token,
                StreamEvent.ToolCallStarted, StreamEvent.ToolCallResult,
                StreamEvent.ToolCallFailed,
                StreamEvent.AskingLlm, StreamEvent.TurnUsage, StreamEvent.Done,
                StreamEvent.SubAgentStarted, StreamEvent.SubAgentEvent,
                StreamEvent.SubAgentDone,
                StreamEvent.ApprovalRequested, StreamEvent.Steered {

    record Token(String text) implements StreamEvent {}

    /** A message of the user that entered the running turn, shown as the user's. */
    record Steered(String messageId, String text) implements StreamEvent {}

    record ToolCallStarted(String toolName, Map<String, Object> arguments) implements StreamEvent {}

    record ToolCallResult(String toolName, String result, long durationMs) implements StreamEvent {}

    /**
     * Fired when a tool invocation could not produce a regular result — e.g. the
     * tool was unknown, threw an exception, or the registry refused to resolve
     * it. The agent loop still feeds {@code error} back to the LLM as a
     * tool-result string (so the model can react), but UI clients receive this
     * event instead of {@link ToolCallResult} for the failed call.
     */
    record ToolCallFailed(String toolName, String error, long durationMs) implements StreamEvent {}

    record AskingLlm() implements StreamEvent {}

    /**
     * What the turn has cost so far: its own total over every model round,
     * including the rounds of earlier executions when it suspended on a tool
     * call and resumed. Sent whenever the loop hands back control, so it
     * arrives on the paths that never reach {@link Done} too — a cancelled
     * turn, or one still waiting for its tools. A later event supersedes an
     * earlier one; the last before the turn ends is its final bill.
     *
     * <p>Separate from {@link Done} on purpose: a turn can end without
     * completing, and the cost is worth reporting exactly then. Sub-agent
     * turns account on their own channel; a tree total is the reader's sum.
     *
     * @param inputTokens  prompt tokens as the providers reported them, summed
     * @param outputTokens completion tokens as the providers reported them, summed
     */
    record TurnUsage(long inputTokens, long outputTokens) implements StreamEvent {}

    record Done() implements StreamEvent {}

    /**
     * A tool call needs a human — pushed on the ROOT turn's channel so the
     * open chat stream shows the approval card immediately. The durable
     * truth is the {@code ToolApprovalRepository} entry, written before this event;
     * the event is only the live mirror of it. {@code originSessionId}/{@code toolTaskId} are set
     * for bubbled requests and route the answer back down.
     */
    record ApprovalRequested(String requestId, String callId, String toolName,
                             Map<String, Object> arguments,
                             SessionId originSessionId, String toolTaskId) implements StreamEvent {}

    /**
     * Fired when a sub-agent run was just dispatched. Carries the run's task id
     * (a correlation key for following SubAgentEvent / SubAgentDone /
     * SubAgentError — not an entity id, so a plain UUID),
     * the target agent's name, the depth of the run in the call tree (0 = root),
     * the spawned sub-session's id, and the {@code input} — the task message the
     * sub-agent was given. The sub-session id is the <em>durable</em> identifier —
     * UI clients key their card/list ids on it so a page reload mid-run can rebuild
     * the same nodes from persisted session state and keep receiving the run's live
     * patches; {@code input} lets the live card show the call's Input immediately,
     * like a normal tool call.
     */
    record SubAgentStarted(UUID taskId, String agentName, int depth, SessionId subSessionId, String input)
            implements StreamEvent {}

    /**
     * Wraps a stream event coming from a sub-agent so the parent stream can carry it
     * to its own subscribers. Wrapping happens once per call-tree level — at depth 2
     * the inner event is itself a SubAgentEvent.
     */
    record SubAgentEvent(UUID taskId, StreamEvent inner) implements StreamEvent {}

    /**
     * Fired after a sub-agent run finished successfully. {@code subSessionId} points
     * at the sub-agent's own conversation/session; UI clients can use it to load the
     * full sub-conversation lazily. {@code finalText} is the sub-agent's final
     * response text — the same string the parent agent receives as the tool result —
     * so a live UI can show the answer inside the sub-agent card without waiting for
     * a page reload. May be {@code null} when the run produced no text.
     */
    record SubAgentDone(UUID taskId, String agentName, SessionId subSessionId, String finalText)
            implements StreamEvent {}
}
