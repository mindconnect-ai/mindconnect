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
     * @param approval what was answered to the tool approval the call asked for last — an approval
     *                 or a rejection, which whoever asked reads; empty for a call that asked nothing
     */
    record Runs(Optional<InterruptionAnswer> approval) implements GoesOn { }

    /**
     * The call ends without running: {@code output} is its result — the reply to what it asked
     * last, where that was no tool approval, or the refusal somebody gave the same call before in
     * the turn.
     */
    record Ends(ToolOutput.Completed output) implements GoesOn { }
}
