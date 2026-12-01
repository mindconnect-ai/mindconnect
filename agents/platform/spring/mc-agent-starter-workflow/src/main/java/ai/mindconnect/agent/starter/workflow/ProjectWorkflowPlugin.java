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
 * {@code run_workflow} for a session whose project keeps workflows in {@code .mindconnect/workflows/},
 * the way a file attached to a chat brings the tool that shows it: offered without the agent naming
 * it, and only while the project has a workflow. The project decides — a {@code run_workflow} the
 * agent names is this one too.
 *
 * <p>The tool is made by the tool registry from a binding that carries what the agent itself may
 * use: each of its tools with its own binding (pins, alias, container settings) and the agents it may
 * call. A step reaches nothing else. A step has nobody to ask, so a tool that would ask for an
 * approval when the agent calls it — by its binding, by a permission rule, or because it changes
 * things and no rule allows it — is handed on as one that asks, and the step refuses it; a tool a
 * rule denies is not handed on at all.
 */
public final class ProjectWorkflowPlugin implements Plugin {

    /**
     * Ahead of the tool registry, so the project's {@code run_workflow} is the one a call reaches, and
     * ahead of the permission filter of the offer, so a rule that denies the tool still takes it away.
     */
    static final int FIRST = -100;

    /** What steers the agent's own toolset, or asks the user, is nothing a workflow step calls. */
    private static final Set<String> NOT_FOR_WORKFLOWS = Set.of(ProjectWorkflowFiles.TOOL, "tool_search", "ask_user");

    @Override
    public String name() {
        return "project-workflows";
    }

    @Override
    public void install(PluginRegistry registry) {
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
        }, FIRST);
    }

    /** The project's {@code run_workflow} for this agent; empty where the project keeps no workflow. */
    private static Optional<Tool> tool(PluginRegistry registry, AgentDefinition agent, Session session) {
        String workingDir = session.workingDirectory().map(Path::toString).orElse(null);
        Optional<ToolRegistry> toolRegistry = registry.find(ToolRegistry.class);
        if (toolRegistry.isEmpty() || !ProjectWorkflowFiles.present(workingDir)) {
            return Optional.empty();
        }
        Optional<ToolCallScope> caller = Optional.of(scope(agent, session));
        List<PermissionRule> rules = registry.all(PermissionRuleSource.class).stream()
                .flatMap(source -> source.rules(session).stream()).toList();
        Optional<PermissionEffect> unruled = registry.findSetting(PermissionPlugin.UNRULED);
        List<Map<String, Object>> callerTools = new ArrayList<>();
        for (ToolBinding binding : bound(registry, agent, session)) {
            if (NOT_FOR_WORKFLOWS.contains(binding.name())) continue;
            // As the permission plugin rules on a call of the agent's: the rules, the setting for un-ruled
            // tools, what the tool says of itself; a binding that asks makes an allowed tool ask.
            PermissionEffect effect = PermissionRule.effectOf(rules, binding.name(), unruled,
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
        ToolCallScope scope = ToolCallScope.ofSession(session.userId(), session.id(), session.workingDirectory(),
                session.additionalDirectories());
        AgentId agentId = agentId(agent);
        return agentId == null ? scope : scope.forAgent(agentId);
    }

    private static AgentId agentId(AgentDefinition agent) {
        return agent.metadata().get(AgentDefinition.AGENT_ID) instanceof String id ? AgentId.of(id) : null;
    }
}
