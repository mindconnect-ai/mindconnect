package ai.mindconnect.agent.session.taskqueue.service;

import java.time.Duration;
import java.util.Optional;

import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolOutput;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.session.domain.AgentContext;

/**
 * Hears what becomes of a tool call from whoever ends it: the task that runs it
 * ({@link ToolCallWorker}), and the task that closes the calls a turn ended with
 * ({@link TurnCloseWorker}). Told before the task goes on: a call's task parks after it asked and
 * ends after its result, and reads what was kept of both when it runs again — so a listener that
 * throws fails that execution.
 */
interface ToolCallListener {

    /**
     * The call cannot go on by itself and asks somebody outside.
     *
     * @param caller the turn that made the call, and its session
     */
    void asked(AgentContext caller, ToolCall call, ToolOutput.Interrupted question);

    /**
     * The call is over.
     *
     * @param output the call's result, also where it is a refusal, what somebody answered or why
     *               the call was closed
     * @param ran    how long the call ran ({@link TurnMessage#withDuration}); empty for a call that
     *               never began to run or ended while it waited for an answer
     */
    void ended(AgentContext caller, ToolCall call, ToolOutput.Completed output, Optional<Duration> ran);
}
