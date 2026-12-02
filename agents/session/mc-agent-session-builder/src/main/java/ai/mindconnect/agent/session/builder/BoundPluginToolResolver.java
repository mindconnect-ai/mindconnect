package ai.mindconnect.agent.session.builder;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.stream.Collectors;

import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.loop.port.out.ToolResolver;
import ai.mindconnect.agent.loop.tool.AliasTool;
import ai.mindconnect.agent.loop.tool.BoundToolResolver;
import ai.mindconnect.agent.session.domain.AgentContext;
import ai.mindconnect.agent.session.domain.PluginTool;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.port.out.SessionToolResolver;

/**
 * The tools a session plugin brings of its own ({@link PluginTool}: the skill tool, the sub-agent tools,
 * {@code fetch_tool_result}, {@code ask_user}) as the agent's binding shapes them ({@link BoundToolResolver}),
 * as a loop shapes the tools it offers of its own. A call under a binding's name finds its tool here; the
 * offer shows each such tool as its bindings shape it where its plugin offers it ({@link #offered}).
 */
final class BoundPluginToolResolver implements SessionToolResolver {

    private final Supplier<List<SessionToolResolver>> toolResolvers;
    private final Supplier<List<PluginTool>> pluginTools;

    /**
     * @param toolResolvers every tool resolver of the runtime, this one among them
     * @param pluginTools   the tools the plugins of the runtime bring of their own
     */
    BoundPluginToolResolver(Supplier<List<SessionToolResolver>> toolResolvers, Supplier<List<PluginTool>> pluginTools) {
        this.toolResolvers = toolResolvers;
        this.pluginTools = pluginTools;
    }

    /** The plugin tools by the names the agent's bindings give them, none of them listed: the plugins offer them. */
    @Override
    public ToolResolver forSession(AgentDefinition agent, Session session) {
        ToolResolver bound = BoundToolResolver.of(bindings(agent), SessionToolResolver.combinedEachTime(
                () -> toolResolvers.get().stream().filter(each -> each != this).toList()).forSession(agent, session));
        return new ToolResolver() {
            @Override
            public List<ToolDefinition> toolDefinitions() {
                return List.of();
            }

            @Override
            public Optional<Tool> resolve(String name) {
                return bound.resolve(name);
            }
        };
    }

    /**
     * {@code offered} with each plugin tool in it as the agent's bindings shape it: in its place, under
     * each binding's name, its own name hidden when a binding shows it under another and none under its own;
     * a tool the agent gets by binding it ({@code ask_user}) is there by the binding alone. A binding of a
     * plugin tool its plugin does not offer, the skill tool without skills say, offers nothing.
     */
    List<ToolDefinition> offered(AgentContext context, List<ToolDefinition> offered) {
        List<ToolBinding> bindings = bindings(context.agent());
        if (bindings.isEmpty()) {
            return offered;
        }
        ToolResolver bound = forSession(context.agent(), context.session());
        List<ToolDefinition> out = new ArrayList<>();
        for (ToolDefinition tool : offered) {
            List<ToolDefinition> shaped = shaped(bindings, bound, binding -> AliasTool.registryName(binding).equals(tool.name()));
            if (shaped.stream().noneMatch(each -> each.name().equals(tool.name())) && !aliasedAway(bindings, tool.name())) {
                add(out, tool);
            }
            shaped.forEach(each -> add(out, each));
        }
        Set<String> bindable = names(PluginTool::bindable);
        shaped(bindings, bound, binding -> bindable.contains(AliasTool.registryName(binding))).forEach(each -> add(out, each));
        return out;
    }

    /** The names of the plugin tools, so that the check of the bindings leaves them to their plugins. */
    Set<String> names() {
        return names(tool -> true);
    }

    private Set<String> names(Predicate<PluginTool> which) {
        return pluginTools.get().stream().filter(which).map(PluginTool::name).collect(Collectors.toUnmodifiableSet());
    }

    /** The bindings of {@code agent} whose tool is one a plugin brings. */
    private List<ToolBinding> bindings(AgentDefinition agent) {
        Set<String> names = names();
        return agent.tools().stream().filter(binding -> names.contains(AliasTool.registryName(binding))).toList();
    }

    private static List<ToolDefinition> shaped(List<ToolBinding> bindings, ToolResolver bound, Predicate<ToolBinding> which) {
        return bindings.stream().filter(which).map(binding -> bound.resolve(binding.name())).flatMap(Optional::stream)
                .map(Tool::definition).toList();
    }

    /** Whether a binding shows the tool {@code name} under another name and none shows it under its own. */
    private static boolean aliasedAway(List<ToolBinding> bindings, String name) {
        return bindings.stream().anyMatch(binding -> AliasTool.registryName(binding).equals(name) && !binding.name().equals(name))
                && bindings.stream().noneMatch(binding -> binding.name().equals(name));
    }

    private static void add(List<ToolDefinition> out, ToolDefinition tool) {
        if (out.stream().noneMatch(present -> present.name().equals(tool.name()))) {
            out.add(tool);
        }
    }
}
