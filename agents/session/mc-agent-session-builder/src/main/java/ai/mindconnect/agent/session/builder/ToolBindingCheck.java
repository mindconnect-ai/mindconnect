package ai.mindconnect.agent.session.builder;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

import org.slf4j.Logger;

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
 * Checks once per agent and set of bindings, at its first offer, that each of its bindings finds its tool among every tool
 * source of the runtime. Without a tool registry the tools handed to the builder are the whole truth: a
 * binding that shapes a tool none has fails the turn, since what it says would be lost without a word.
 * With a registry the installation decides which tools there are: a tool it switched off is left out
 * with an info line, a tool no source knows at all with a warning, and the agent runs with the rest. Each
 * is said once per agent name and tool, however often the agent's settings change; a tool the registry
 * cannot make for a reason of its own, such as a key nobody set, the registry says itself. A binding of a
 * tool a plugin brings of its own is left to that plugin, which offers the tool only where there is something to call.
 */
final class ToolBindingCheck {

    private final Supplier<List<SessionToolResolver>> toolResolvers;
    private final Supplier<Optional<ToolRegistry>> toolRegistry;
    private final Supplier<Set<String>> pluginTools;
    private final Logger log;
    /** The bindings last checked, per agent name: a change of another setting does not add an entry or check again. */
    private final Map<String, List<ToolBinding>> checked = new ConcurrentHashMap<>();
    /** Agent name and tool name of each line said. */
    private final Set<List<String>> told = ConcurrentHashMap.newKeySet();

    /** @param pluginTools the names of the tools the plugins of the runtime bring of their own */
    ToolBindingCheck(Supplier<List<SessionToolResolver>> toolResolvers, Supplier<Optional<ToolRegistry>> toolRegistry,
                     Supplier<Set<String>> pluginTools, Logger log) {
        this.toolResolvers = toolResolvers;
        this.toolRegistry = toolRegistry;
        this.pluginTools = pluginTools;
        this.log = log;
    }

    /** {@code offered} as it is, once the agent's bindings are checked. */
    List<ToolDefinition> check(AgentContext context, List<ToolDefinition> offered) {
        AgentDefinition agent = context.agent();
        if (agent.tools().equals(checked.get(agent.name()))) {
            return offered;
        }
        ToolResolver toolResolver = SessionToolResolver.combinedEachTime(toolResolvers).forSession(agent, context.session());
        Set<String> ofPlugins = pluginTools.get();
        AgentDefinition checkedAgent = agent.withToolBindings(agent.tools().stream()
                .filter(binding -> !ofPlugins.contains(AliasTool.registryName(binding))).toList());
        Optional<ToolRegistry> registry = toolRegistry.get();
        if (registry.isEmpty()) {
            BoundToolResolver.requireTools(checkedAgent, toolResolver, "the tools of the runtime");
        } else {
            missing(checkedAgent, toolResolver, offered).forEach(binding -> tellLeftOut(agent, binding, registry.get()));
        }
        checked.put(agent.name(), agent.tools());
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

    private void tellLeftOut(AgentDefinition agent, ToolBinding binding, ToolRegistry registry) {
        String toolName = AliasTool.registryName(binding);
        if (registry.root().unavailableBecause(toolName).isPresent() || !told.add(List.of(agent.name(), toolName))) {
            return;
        }
        if (registry.root().knownToolNames().contains(toolName)) {
            log.info("The agent '{}' goes without the tool '{}': the installation does not offer it here",
                    agent.name(), toolName);
        } else {
            log.warn("The agent '{}' binds the tool '{}', which no tool source of this runtime provides;"
                    + " the agent runs without it", agent.name(), toolName);
        }
    }
}
