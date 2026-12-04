package ai.mindconnect.agent.session.taskqueue.service;

import java.util.Optional;

import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolOutput;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.session.domain.AgentContext;
import ai.mindconnect.agent.session.domain.SessionHook;
import ai.mindconnect.agent.session.domain.ToolInvocation;
import ai.mindconnect.agent.session.port.out.SessionToolResolver;
import ai.mindconnect.agent.session.service.HookRunner;

/**
 * Runs a tool call of a session: the session's hooks around the tool, which is looked up for the
 * agent and the session when the call runs. What the hooks decide — to ask first, to refuse — and
 * what the tool gives back come out as one output.
 */
final class SessionToolRunner {

    private final SessionToolResolver sessionToolResolver;
    private final HookRunner hookRunner;

    SessionToolRunner(SessionToolResolver sessionToolResolver, HookRunner hookRunner) {
        this.sessionToolResolver = sessionToolResolver;
        this.hookRunner = hookRunner;
    }

    /**
     * Runs the hooks and the tool.
     *
     * @param caller the turn that made the call, and its session
     * @param answer what was answered to the call's tool approval, when it asked for one
     */
    ToolOutput run(AgentContext caller, ToolCall call, Optional<InterruptionAnswer> answer) {
        return hookRunner.run(SessionHook.TOOL_CALL, new ToolInvocation(caller, call, answer),
                invocation -> run(invocation.call(), invocation.context()));
    }

    private ToolOutput run(ToolCall call, AgentContext context) {
        Optional<Tool> tool = sessionToolResolver.forSession(context.agent(), context.session()).resolve(call.toolName());
        if (tool.isEmpty()) {
            return ToolOutput.failed("Error: there is no tool named " + call.toolName());
        }
        try {
            return tool.get().execute(call);
        } catch (RuntimeException e) {
            // A tool that throws must not take the turn with it: the model reads the error and decides.
            return ToolOutput.failed("Error: " + e.getMessage());
        }
    }
}
