package ai.mindconnect.agent.loop.domain;

import java.util.Optional;

/**
 * How a tool call stands, as the messages of its turn say it ({@link TurnHistory#stateOf}): the
 * one reading for whoever runs a call, in a bare loop and in a session. Nobody keeps a call's
 * state anywhere else.
 */
public sealed interface ToolCallState {

    /** The call has its result: it is over, and nothing of it is run or written again. */
    record Over(TurnMessage result) implements ToolCallState { }

    /** What the call asked last has no answer: it waits until somebody gives one. */
    record Waits(TurnMessage question) implements ToolCallState { }

    /** The call goes on — it runs, or ends with what its state says: what an executor is handed. */
    sealed interface GoesOn extends ToolCallState { }

    /**
     * The call runs.
     *
     * @param approval the answer that approved the call, where it asked for a tool approval; empty for
     *                 a call that asked nothing. Never a rejection: a rejected call {@link Ends}
     */
    record Runs(Optional<InterruptionAnswer> approval) implements GoesOn {

        public Runs {
            if (approval.isPresent() && !approval.get().approved()) {
                throw new IllegalArgumentException("A call that was not approved does not run: " + approval.get());
            }
        }
    }

    /**
     * The call ends without running: {@code output} is its result — the refusal where its approval
     * was rejected, by somebody or by the time limit, or where somebody refused the same call before
     * in the turn; the reply where it asked anything but a tool approval.
     */
    record Ends(ToolOutput.Completed output) implements GoesOn { }
}
