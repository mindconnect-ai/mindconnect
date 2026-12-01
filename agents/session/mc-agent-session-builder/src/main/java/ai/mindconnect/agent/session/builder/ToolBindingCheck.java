package ai.mindconnect.agent.session.builder;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.port.out.ToolResolver;
import ai.mindconnect.agent.loop.tool.AliasTool;
import ai.mindconnect.agent.loop.tool.BoundToolResolver;
import ai.mindconnect.agent.session.domain.AgentContext;
import ai.mindconnect.agent.session.port.out.SessionToolResolver;
import ai.mindconnect.agent.tool.port.out.ToolRegistry;

/**
 * Checks once per agent, at its first offer, that each of its bindings finds its tool among every tool
 * source of the runtime. Without a tool registry the tools handed to the builder are the whole truth: a
 * binding that shapes a tool none has fails the turn, since what it says would be lost without a word.
 * With a registry the installation decides which tools there are: a tool it switched off is left out
 * with an info line, a tool no source knows at all with a warning, and the agent runs with the rest.
 */
final class ToolBindingCheck {

    private static final Logger log = LoggerFactory.getLogger(ToolBindingCheck.class);

    private final Supplier<List<SessionToolResolver>> toolResolvers;
    private final Supplier<Optional<ToolRegistry>> toolRegistry;
    private final Set<AgentDefinition> checked = ConcurrentHashMap.newKeySet();

    ToolBindingCheck(Supplier<List<SessionToolResolver>> toolResolvers, Supplier<Optional<ToolRegistry>> toolRegistry) {
        this.toolResolvers = toolResolvers;
        this.toolRegistry = toolRegistry;
    }

    /** {@code offered} as it is, once the agent's bindings are checked. */
    List<ToolDefinition> check(AgentContext context, List<ToolDefinition> offered) {
        AgentDefinition agent = context.agent();
        if (checked.contains(agent)) {
            return offered;
        }
        ToolResolver toolResolver = SessionToolResolver.combinedEachTime(toolResolvers).forSession(agent, context.session());
        Optional<ToolRegistry> registry = toolRegistry.get();
        if (registry.isEmpty()) {
            BoundToolResolver.requireTools(agent, toolResolver, "the tools of the runtime");
        } else {
            missing(agent, toolResolver, offered).forEach(binding -> tellLeftOut(agent, binding, registry.get()));
        }
        checked.add(agent);
        return offered;
    }

    /**
     * The bindings of {@code agent} whose tool no resolver of {@code toolResolver} answers and that no plugin added
     * to {@code offered} under the binding's name: {@code fetch_tool_result} comes from a plugin, not a resolver.
     */
    static List<ToolBinding> missing(AgentDefinition agent, ToolResolver toolResolver, List<ToolDefinition> offered) {
        return agent.tools().stream()
                .filter(binding -> toolResolver.resolve(binding.name()).isEmpty()
                        && offered.stream().noneMatch(tool -> tool.name().equals(binding.name())))
                .toList();
    }

    private static void tellLeftOut(AgentDefinition agent, ToolBinding binding, ToolRegistry registry) {
        String toolName = AliasTool.registryName(binding);
        if (root(registry).knownToolNames().contains(toolName)) {
            log.info("The agent '{}' goes without the tool '{}': the installation does not offer it here",
                    agent.name(), toolName);
        } else {
            log.warn("The agent '{}' binds the tool '{}', which no tool source of this runtime provides;"
                    + " the agent runs without it", agent.name(), toolName);
        }
    }

    /** The registry beneath every layer: it knows the tools that a layer above switches off. */
    private static ToolRegistry root(ToolRegistry registry) {
        ToolRegistry root = registry;
        while (root.source() != root) {
            root = root.source();
        }
        return root;
    }
}
