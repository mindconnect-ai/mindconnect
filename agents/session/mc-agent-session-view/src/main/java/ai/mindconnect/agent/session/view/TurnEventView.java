package ai.mindconnect.agent.session.view;

import java.time.Duration;
import java.util.Map;
import java.util.Optional;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnOutcome.IncompleteReason;
import ai.mindconnect.agent.session.domain.TurnStatus;

/**
 * An event of a turn as a client shows it: what {@link TurnEventViewMapper} makes of the events
 * of a session's stream. The cases carry the names of the events they come from — a question
 * that of the interruption its message is; what a client does not show has no case.
 */
public sealed interface TurnEventView
        permits TurnEventView.AskingLlm, TurnEventView.TextDelta, TurnEventView.Thinking,
                TurnEventView.ToolCallStarted, TurnEventView.ToolCallResult, TurnEventView.ToolCallFailed,
                TurnEventView.InterruptionRequested, TurnEventView.InterruptionResolved, TurnEventView.TurnUsage,
                TurnEventView.Done, TurnEventView.Failed, TurnEventView.Cancelled, TurnEventView.Steered,
                TurnEventView.SubAgentStarted,
                TurnEventView.SubAgentDone, TurnEventView.SubAgentEvent, TurnEventView.PluginEvent {

    /** The model is asked. */
    record AskingLlm() implements TurnEventView {}

    /** A fragment of the answer text the model is writing. */
    record TextDelta(String text) implements TurnEventView {}

    /** A fragment of the model's readable reasoning. */
    record Thinking(String text) implements TurnEventView {}

    /**
     * A tool call began. Several may run at once: each is told, and its end names the same
     * {@code callId} — a {@link ToolCallResult} or a {@link ToolCallFailed}.
     */
    record ToolCallStarted(String callId, String toolName, Map<String, Object> arguments) implements TurnEventView {}

    /** @param duration how long the call ran; empty where nobody measured it */
    record ToolCallResult(String callId, String toolName, String result, Optional<Duration> duration)
            implements TurnEventView {}

    /** @param duration how long the call ran; empty where nobody measured it, or it never ran */
    record ToolCallFailed(String callId, String toolName, String error, Optional<Duration> duration)
            implements TurnEventView {}

    /**
     * A tool call asks a person and waits for the answer — whether it may run, a question to the
     * user, what a tool of its own kind asks. Shown with the turn whoever asks: its user answers it.
     * The question is the {@link Interruption} the list of open questions holds too; told the moment
     * it is asked, its {@code requestedAt} is not known yet, and of its call no more than the id and
     * the tool.
     */
    record InterruptionRequested(Interruption interruption) implements TurnEventView {

        /** What an answer names: the id of the call that waits ({@link Interruption#id()}). */
        public String interruptionId() {
            return interruption.id();
        }

        /** What is asked ({@link Interruption#kind()}). */
        public String kind() {
            return interruption.kind();
        }

        /** The tool of the call that waits. */
        public String toolName() {
            return interruption.call().toolName();
        }

        /** What whoever answers needs to know ({@link Interruption#details()}). */
        public Map<String, Object> details() {
            return interruption.details();
        }

        /** The session the call was made in — a sub-agent's when one asks. */
        public SessionId sessionId() {
            return interruption.sessionId();
        }

        /** The turn whose call waits. */
        public TurnId turnId() {
            return interruption.turnId();
        }

        /** The arguments the tool runs with, which a person approves; empty where the details name none. */
        public Map<String, Object> runsWith() {
            return interruption.runsWith();
        }

        /** Whether "allow for this session" would count for this approval ({@link Interruption#approvableForSession()}). */
        public boolean approvableForSession() {
            return interruption.approvableForSession();
        }

        /** What the agent asks the user, for a {@link Interruption#USER_INPUT}; empty for every other kind. */
        public Optional<String> question() {
            return interruption.question();
        }
    }

    /** What a call asked no longer waits, so whoever shows the question takes it away. */
    record InterruptionResolved(String interruptionId, String kind, Resolution resolution) implements TurnEventView {

        /** How the question was settled. */
        public enum Resolution {
            /** The call may run. */
            APPROVED,
            /** The call may not run. */
            REJECTED,
            /** Nobody answered within the time limit: the call was rejected as by a user. */
            TIMED_OUT,
            /** A reply in words, which is the call's result. */
            ANSWERED
        }
    }

    /** What the turn has cost; only the turn's own. */
    record TurnUsage(long inputTokens, long outputTokens) implements TurnEventView {}

    /**
     * The turn came to its end, as {@code SessionStreamEvent.Done} says it.
     *
     * @param text     the answer; empty for a turn that ended without one
     * @param roundCap the round cap a completed turn reached, answering in a last call that could call
     *                 no tool; empty when it answered before
     */
    record Done(TurnStatus status, String text, Optional<IncompleteReason> incompleteReason,
                Optional<Integer> roundCap) implements TurnEventView {}

    /** The turn failed; {@code message} says why. */
    record Failed(String message) implements TurnEventView {}

    /** The turn was cancelled. */
    record Cancelled() implements TurnEventView {}

    /** A message of the user that entered the running turn, shown as the user's. */
    record Steered(String messageId, String text) implements TurnEventView {}

    /**
     * A sub-agent began.
     *
     * @param taskId       the task the sub-agent's turn runs as: the same for every event of that turn
     * @param subSessionId the sub-agent's own session
     */
    record SubAgentStarted(String taskId, String agentName, SessionId subSessionId) implements TurnEventView {}

    /**
     * A sub-agent is over: {@code status} how it ended, {@code text} its answer, the one its caller receives,
     * {@code error} why it broke off when it failed.
     */
    record SubAgentDone(String taskId, String agentName, SessionId subSessionId, TurnStatus status, String text,
                        String error) implements TurnEventView {}

    /** What a sub-agent's turn reports, under the task it runs as, however deep it is nested. */
    record SubAgentEvent(String taskId, TurnEventView inner) implements TurnEventView {}

    /**
     * An event of a kind a plugin defines, with the details the plugin gave it. The runtime does not know
     * what it means; a client that knows the {@code kind} shows it, every other client passes it by.
     */
    record PluginEvent(String kind, Map<String, Object> details) implements TurnEventView {}
}
