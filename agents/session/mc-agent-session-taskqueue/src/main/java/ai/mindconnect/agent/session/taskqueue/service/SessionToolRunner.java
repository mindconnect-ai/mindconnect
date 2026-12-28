package ai.mindconnect.agent.session.taskqueue.service;

import java.util.Optional;

import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolOutput;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.session.domain.AgentContext;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionHook;
import ai.mindconnect.agent.session.domain.ToolInvocation;
import ai.mindconnect.agent.session.port.out.SessionToolResolver;
import ai.mindconnect.agent.session.service.HookRunner;
import ai.mindconnect.agent.tool.domain.ToolCallScope;
import ai.mindconnect.agent.tool.domain.ToolExecution;
import ai.mindconnect.agent.tool.domain.ToolHook;

/**
 * Runs a tool call of a session: the hooks of every tool call, inside them the session's own, and
 * inside those the tool, which is looked up for the agent and the session when the call runs. What
 * the hooks decide — to ask first, to refuse — and what the tool gives back come out as one output.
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
     * @param answer the answer that approved the call, when it asked for a tool approval
     */
    ToolOutput run(AgentContext caller, ToolCall call, Optional<InterruptionAnswer> answer) {
        return hookRunner.run(ToolHook.CALL, execution(caller, call),
                execution -> hookRunner.run(SessionHook.TOOL_CALL, new ToolInvocation(caller, execution.call(), answer),
                        invocation -> run(invocation.call(), invocation.context())));
    }

    /** The call as the hooks of every tool call read it: the agent's binding of the tool, for the session's user. */
    private static ToolExecution execution(AgentContext caller, ToolCall call) {
        Session session = caller.session();
        AgentDefinition agent = caller.agent();
        Optional<AgentId> agentId = agent.metadata().get(AgentDefinition.AGENT_ID) instanceof String id
                ? Optional.of(AgentId.of(id)) : Optional.empty();
        return new ToolExecution(call, agent.binding(call.toolName()).orElse(ToolBinding.of(call.toolName())),
                new ToolCallScope(Optional.ofNullable(session.userId()), Optional.of(session.id()), agentId,
                        Optional.of(session.id()), session.directories()));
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
