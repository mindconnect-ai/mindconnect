package ai.mindconnect.agent.session.domain;

import java.util.Optional;

import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.ToolCall;

/**
 * One run of a tool.
 *
 * @param answer the answer that approved this call, when it asked for a tool approval; the hook that
 *               asked reads here that it was given, and whether to remember it. Never a rejection: a
 *               rejected call is not run and reaches no hook
 */
public record ToolInvocation(AgentContext context, ToolCall call, Optional<InterruptionAnswer> answer) { }
