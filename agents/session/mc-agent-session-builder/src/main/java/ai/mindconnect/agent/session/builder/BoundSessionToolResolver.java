package ai.mindconnect.agent.session.builder;

import java.util.List;

import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.port.out.ToolResolver;
import ai.mindconnect.agent.loop.tool.BoundToolResolver;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.port.out.SessionToolResolver;

/**
 * The tools of a resolver the program handed to the builder, each as the agent's binding shapes it
 * ({@link BoundToolResolver}): what the tool registry of an installation does for its tools. A tool a
 * plugin offers of its own (skills, sub-agents) takes the binding's description in the offer ({@link #described}).
 */
final class BoundSessionToolResolver implements SessionToolResolver {

    private final SessionToolResolver toolResolver;

    BoundSessionToolResolver(SessionToolResolver toolResolver) {
        this.toolResolver = toolResolver;
    }

    @Override
    public ToolResolver forSession(AgentDefinition agent, Session session) {
        ToolResolver given = toolResolver.forSession(agent, session);
        return ToolResolver.combined(BoundToolResolver.of(agent.tools(), given), given);
    }

    /**
     * {@code offered} with each tool in the description the agent's binding of its name gives: a tool a
     * plugin adds to the offer is not made by a resolver this class wraps, so its binding would say nothing.
     */
    static List<ToolDefinition> described(AgentDefinition agent, List<ToolDefinition> offered) {
        List<ToolBinding> describing = agent.tools().stream()
                .filter(binding -> binding.description().filter(description -> !description.isBlank()).isPresent())
                .toList();
        if (describing.isEmpty()) {
            return offered;
        }
        return offered.stream().map(tool -> describing.stream().filter(binding -> binding.name().equals(tool.name()))
                .findFirst().map(binding -> new ToolDefinition(tool.name(), binding.description().orElseThrow(),
                        tool.parametersSchema()))
                .orElse(tool)).toList();
    }
}
