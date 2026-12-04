package ai.mindconnect.agent.session.domain;

import java.util.Optional;

import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.ToolCall;

/**
 * One run of a tool.
 *
 * @param answer what was answered to this call's tool approval, when the call asked for one and
 *               its task goes on with the answer — somebody's, or the approval time limit's
 *               rejection. The hook that asked reads its own answer here; the turn service does
 *               not interpret it
 */
public record ToolInvocation(AgentContext context, ToolCall call, Optional<InterruptionAnswer> answer) { }
