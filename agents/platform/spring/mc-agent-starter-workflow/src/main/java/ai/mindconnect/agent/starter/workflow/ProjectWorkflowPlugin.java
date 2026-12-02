package ai.mindconnect.agent.starter.workflow;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.PermissionEffect;
import ai.mindconnect.agent.loop.domain.PermissionRule;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.loop.port.out.ToolResolver;
import ai.mindconnect.agent.plugin.permission.PermissionPlugin;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.loop.tool.AliasTool;
import ai.mindconnect.agent.session.domain.PluginTool;
import ai.mindconnect.agent.session.domain.SessionHook;
import ai.mindconnect.agent.session.port.out.PermissionRuleSource;
import ai.mindconnect.agent.session.port.out.SessionToolResolver;
import ai.mindconnect.agent.tool.domain.ToolCallScope;
import ai.mindconnect.agent.tool.port.out.ToolEnvironment;
import ai.mindconnect.agent.tool.port.out.ToolRegistry;
import ai.mindconnect.agent.tool.port.out.UserToolSource;
import ai.mindconnect.agent.tools.workflow.project.ProjectWorkflowFiles;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * {@code run_workflow} for a session whose project keeps workflows in {@code .mindconnect/workflows/}:
 * offered without the agent naming it, and only while the project has a workflow.
 *
 * <p>A step reaches only what the agent itself may use. A step has nobody to ask, so a tool that
 * would ask for an approval is handed on as one that asks, and the step refuses it; a tool a rule
 * denies is not handed on at all.
 */
public final class ProjectWorkflowPlugin implements Plugin {

    /** Ahead of the tool registry, so the project's {@code run_workflow} is the one a call reaches. */
    static final int FIRST = -100;

    @Override
    public String name() {
        return "project-workflows";
    }

    @Override
    public void install(PluginRegistry registry) {
        registry.contribute(PluginTool.class, PluginTool.offered(ProjectWorkflowFiles.TOOL));
        registry.contribute(SessionToolResolver.class, (agent, session) -> new ToolResolver() {
            @Override
            public List<ToolDefinition> toolDefinitions() {
                return tool(registry, agent, session).map(tool -> List.of(tool.definition())).orElse(List.of());
            }

            @Override
            public Optional<Tool> resolve(String name) {
                return ProjectWorkflowFiles.TOOL.equals(name) ? tool(registry, agent, session) : Optional.empty();
            }
        }, FIRST);
        // At the default order, as the other plugins that add a tool of their own: the agent's bindings
        // then shape it, and the permission filter rules on it.
        registry.after(SessionHook.TOOL_OFFER, (context, tools) -> {
            if (tools.stream().anyMatch(tool -> ProjectWorkflowFiles.TOOL.equals(tool.name()))) {
                return tools;
            }
            Optional<Tool> workflows = tool(registry, context.agent(), context.session());
            if (workflows.isEmpty()) {
                return tools;
            }
            List<ToolDefinition> offered = new ArrayList<>(tools);
            offered.add(workflows.get().definition());
            return offered;
        });
    }

    /** The project's {@code run_workflow} for this agent; empty where the project keeps no workflow. */
    private static Optional<Tool> tool(PluginRegistry registry, AgentDefinition agent, Session session) {
        String workingDir = session.directories().workingDirectory().map(Path::toString).orElse(null);
        Optional<ToolRegistry> toolRegistry = registry.find(ToolRegistry.class);
        if (toolRegistry.isEmpty() || !ProjectWorkflowFiles.present(workingDir)) {
            return Optional.empty();
        }
        Optional<ToolCallScope> caller = Optional.of(scope(agent, session));
        List<PermissionRule> rules = registry.all(PermissionRuleSource.class).stream()
                .flatMap(source -> source.rules(session).stream()).toList();
        Optional<PermissionEffect> unruled = registry.findSetting(PermissionPlugin.UNRULED);
        // A step reaches its tools through the tool registry: a tool a plugin brings of its own, run_workflow,
        // tool_search or ask_user say, is none it can call, under whatever name the agent binds it.
        Set<String> pluginTools = PluginTool.names(registry);
        List<Map<String, Object>> callerTools = new ArrayList<>();
        for (ToolBinding binding : bound(registry, agent, session)) {
            if (pluginTools.contains(AliasTool.registryName(binding))) continue;
            // As the permission plugin rules on a call of the agent's: the rules, the setting for un-ruled
            // tools, what the tool says of itself; a binding that asks makes an allowed tool ask.
            PermissionEffect effect = PermissionRule.effectOf(rules, binding.name(), AliasTool.registryName(binding), unruled,
                    () -> toolRegistry.get().resolve(binding, caller).map(Tool::needsApproval).orElse(false));
            if (effect == PermissionEffect.DENY) continue;
            boolean asks = effect != PermissionEffect.ALLOW || binding.needsApproval();
            callerTools.add(ProjectWorkflowFiles.callerTool(binding.withNeedsApproval(asks)));
        }
        Map<String, Object> overrides = new LinkedHashMap<>();
        overrides.put(ProjectWorkflowFiles.CALLER_TOOLS, List.copyOf(callerTools));
        overrides.put(ProjectWorkflowFiles.CALLER_AGENTS, List.copyOf(agent.subAgents()));
        return toolRegistry.get().resolve(ToolBinding.of(ProjectWorkflowFiles.TOOL).withOverrides(overrides), caller);
    }

    /** What the agent binds, with the user's own laid over it in a session that user chats in. */
    private static List<ToolBinding> bound(PluginRegistry registry, AgentDefinition agent, Session session) {
        if (session.parentId().isPresent() || session.userId() == null) {
            return agent.tools();
        }
        return registry.find(ToolEnvironment.class).flatMap(env -> env.get(UserToolSource.class))
                .map(source -> source.apply(session.userId(), agentId(agent), agent.tools()))
                .orElse(agent.tools());
    }

    private static ToolCallScope scope(AgentDefinition agent, Session session) {
        ToolCallScope scope = ToolCallScope.ofSession(session.userId(), session.id(), session.directories());
        AgentId agentId = agentId(agent);
        return agentId == null ? scope : scope.forAgent(agentId);
    }

    private static AgentId agentId(AgentDefinition agent) {
        return agent.metadata().get(AgentDefinition.AGENT_ID) instanceof String id ? AgentId.of(id) : null;
    }
}
