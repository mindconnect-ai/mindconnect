package ai.mindconnect.agent.tools.workflow;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.tool.domain.ToolCallScope;

import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.TimeoutException;
import java.util.function.BiFunction;
import java.util.function.Function;

/**
 * One agent-call step: a chat turn with an agent, stored or defined by the step, and its answer.
 *
 * <p>The turn runs as the user of the caller's {@link ToolCallScope}, so the
 * agent uses that user's connections; only a run on nobody's behalf falls back
 * to {@value #WORKFLOW_USER}. A turn that stops for an approval cannot be
 * answered from inside a workflow, so it fails the step at once, naming the
 * tools that asked.
 */
public final class WorkflowAgentCalls {

    /** The user an agent call runs as when the workflow runs on nobody's behalf. */
    public static final String WORKFLOW_USER = "workflow";
    /** The type of an agent-call step's session — kept out of the chat's history. */
    public static final String SESSION_TYPE = "workflow";

    /** The turn a step has sent its message into and waits for. */
    public interface PendingAnswer {

        /**
         * What the turn came to first, waited for at most {@code timeout}; fails when the turn failed.
         *
         * @throws TimeoutException if the turn still runs when the time limit has passed
         */
        Outcome await(Duration timeout) throws TimeoutException;

        void cancel();
    }

    /**
     * @param text         the agent's answer; {@code null} when the turn stopped to ask instead
     * @param toolsWaiting the tools the turn asks an approval for; empty when it answered
     */
    public record Outcome(String text, List<String> toolsWaiting) {

        public Outcome {
            toolsWaiting = List.copyOf(toolsWaiting);
        }
    }

    private final BiFunction<SessionId, String, PendingAnswer> submit;
    private final Duration timeout;

    /**
     * @param submit  sends the message into the session
     * @param timeout how long a step waits for the turn
     */
    public WorkflowAgentCalls(BiFunction<SessionId, String, PendingAnswer> submit, Duration timeout) {
        this.submit = Objects.requireNonNull(submit, "submit");
        this.timeout = Objects.requireNonNull(timeout, "timeout");
    }

    /**
     * Asks the agent {@code agentName} in the session {@code open} opens of {@link #SESSION_TYPE} for the user:
     * {@code caller}'s user — the user the workflow runs for — or {@value #WORKFLOW_USER} when the run has no
     * caller or the caller no user.
     */
    public String call(String agentName, Function<UserId, SessionId> open, String message, ToolCallScope caller) {
        UserId user = caller == null ? UserId.of(WORKFLOW_USER) : caller.userId().orElse(UserId.of(WORKFLOW_USER));
        SessionId session = open.apply(user);
        PendingAnswer handle = submit.apply(session, message);
        Outcome result;
        try {
            result = handle.await(timeout);
        } catch (TimeoutException e) {
            handle.cancel();
            throw new RuntimeException("Agent call to '" + agentName + "' gave no answer within "
                    + timeout.toMinutes() + " min", e);
        } catch (RuntimeException e) {
            // A wait that is interrupted fails and leaves the thread interrupted.
            if (Thread.currentThread().isInterrupted()) {
                handle.cancel();
                throw new RuntimeException("Agent call to '" + agentName + "' was interrupted", e);
            }
            throw new RuntimeException("Agent call to '" + agentName + "' failed: " + e.getMessage(), e);
        }
        if (result.text() == null) {
            handle.cancel();
            String tools = result.toolsWaiting().stream().distinct()
                    .reduce((a, b) -> a + ", " + b).orElse("a tool");
            throw new RuntimeException("Agent '" + agentName + "' stopped to ask for approval of " + tools
                    + ", which a workflow step cannot give. Let the agent run " + tools
                    + " without approval, or call it from a chat instead.");
        }
        return result.text();
    }
}
