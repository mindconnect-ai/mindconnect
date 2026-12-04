package ai.mindconnect.agent.session.taskqueue.service;

import java.time.Duration;

import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolOutput;
import ai.mindconnect.agent.session.domain.AgentContext;

/**
 * Hears what becomes of a tool call from the task that runs it ({@link ToolCallWorker}). Told
 * before the task goes on: the task parks after it asked and ends after its result, and reads
 * what was kept of both when it runs again — so a listener that throws fails that execution.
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
     * @param output the call's result, also where it is a refusal or what somebody answered
     * @param ran    how long the call ran; the time somebody took to answer is not in it
     */
    void ended(AgentContext caller, ToolCall call, ToolOutput.Completed output, Duration ran);
}
