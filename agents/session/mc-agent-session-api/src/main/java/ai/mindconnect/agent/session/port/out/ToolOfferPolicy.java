package ai.mindconnect.agent.session.port.out;

import java.util.List;

import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.session.domain.AgentContext;

/**
 * The last step of an offer, which the runtime takes after every hook at {@code SessionHook.TOOL_OFFER}:
 * the agent's bindings shape the tools the plugins added, and what the permission decision denies is
 * taken out. Not a hook, so that no plugin can add a tool after the decision, whatever its order.
 */
@FunctionalInterface
public interface ToolOfferPolicy {

    List<ToolDefinition> finish(AgentContext context, List<ToolDefinition> offered);
}
