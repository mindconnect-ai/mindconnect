package ai.mindconnect.namespace.access.service;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.domain.AccessPrincipal;
import ai.mindconnect.agent.access.domain.TokenGroupAttribute;
import ai.mindconnect.agent.access.port.in.AccessPolicy;
import ai.mindconnect.agent.access.port.in.PrincipalResolver;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.ToolOutput;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.session.domain.SessionHook;
import ai.mindconnect.agent.tool.domain.ToolHook;
import ai.mindconnect.agent.tool.port.out.ToolRegistry;
import ai.mindconnect.plugin.hook.BeforeOutcome;
import ai.mindconnect.plugin.Ordered;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * The tools a user may {@link AccessAction#USE use}: what the model is offered in a session, and what a call
 * may run, in a turn or outside one. A tool is asked about by its name and the group it is registered in; one
 * of an MCP server — the group {@value #MCP_GROUP}, the server its subgroup — needs the server as well, and one
 * that runs a stored workflow — {@code workflow_<id>} in the group {@value #WORKFLOW_GROUP} — the workflow. A
 * session acts for its user, in the namespace of the scope it runs in, and so does each sub-agent's session for
 * the same user: what its agent names and its user may, both. A call without a user is the system's, and keeps
 * every tool.
 */
public final class ToolAccessHook {

    /** The group the tools of the MCP servers are registered in, the server being the subgroup. */
    static final String MCP_GROUP = "mcp";

    /**
     * The group the tools of the stored workflows are registered in, each named {@code workflow_<id>}, as the
     * workflow tools name them — a module this one does not see.
     */
    static final String WORKFLOW_GROUP = "workflow";

    private static final String WORKFLOW_PREFIX = WORKFLOW_GROUP + "_";

    private final Supplier<Scope> scope;
    private final Supplier<PrincipalResolver> principalResolver;
    private final Supplier<AccessPolicy> policy;
    private final Supplier<Optional<ToolRegistry>> toolRegistry;

    ToolAccessHook(Supplier<Scope> scope, Supplier<PrincipalResolver> principalResolver,
                     Supplier<AccessPolicy> policy, Supplier<Optional<ToolRegistry>> toolRegistry) {
        this.scope = scope;
        this.principalResolver = principalResolver;
        this.policy = policy;
        this.toolRegistry = toolRegistry;
    }

    /**
     * The filter on {@code registry}'s policy, principals and tools: the tools the session's user may not use
     * are taken from the offer after every plugin has added its own, and a call of one, which the model was
     * not offered, is answered in the tool's place before anything else is asked — at the hooks of every tool
     * call and listing, so both hold for a caller without a session too.
     */
    public static void hookInto(PluginRegistry registry, Supplier<Scope> scope) {
        ToolAccessHook filter = new ToolAccessHook(scope, () -> registry.get(PrincipalResolver.class),
                () -> registry.get(AccessPolicy.class), () -> registry.find(ToolRegistry.class));
        // After-hooks run the highest order first: at the first order, the filter runs after every other.
        registry.after(SessionHook.TOOL_OFFER,
                (context, offered) -> filter.offered(Optional.ofNullable(context.session().userId()), offered), Ordered.FIRST);
        registry.after(ToolHook.LISTING, (listedFor, listed) -> filter.offered(listedFor.userId(), listed), Ordered.FIRST);
        // Asked by the tool's own name: a binding that offers it under another one names no tool the policy knows.
        registry.before(ToolHook.CALL, execution -> filter.allows(execution.scope().userId(), execution.binding().toolName())
                ? BeforeOutcome.proceed(execution)
                : BeforeOutcome.stop(ToolOutput.failed("Error: " + execution.call().toolName()
                        + " is not permitted for this user")), Ordered.FIRST);
    }

    /** {@code offered} without the tools {@code user} may not use. */
    public List<ToolDefinition> offered(Optional<UserId> user, List<ToolDefinition> offered) {
        if (user.isEmpty() || offered.isEmpty()) {
            return offered;
        }
        AccessPrincipal who = principalOf(user.get());
        Optional<ToolRegistry> registry = toolRegistry.get();
        Map<String, String> groups = groupsByTool(registry);
        return offered.stream().filter(tool -> uses(who, tool.name(), groups, registry)).toList();
    }

    /** Whether {@code user} may use {@code toolName}: the second line, for a call the offer did not make. */
    public boolean allows(Optional<UserId> user, String toolName) {
        if (user.isEmpty()) {
            return true;
        }
        Optional<ToolRegistry> registry = toolRegistry.get();
        return uses(principalOf(user.get()), toolName, groupsByTool(registry), registry);
    }

    private boolean uses(AccessPrincipal who, String toolName, Map<String, String> groups, Optional<ToolRegistry> registry) {
        String group = groups.get(toolName);
        AccessResource.Tool tool = AccessResource.Tool.of(toolName).withGroup(group);
        if (!policy.get().allows(who, AccessAction.USE, tool)) {
            return false;
        }
        String server = MCP_GROUP.equals(group) ? registry.flatMap(r -> r.subgroup(toolName)).orElse(null) : null;
        if (server != null && !policy.get().allows(who, AccessAction.USE, AccessResource.McpServer.of(server))) {
            return false;
        }
        AccessResource.Workflow workflow = workflowOf(toolName, group);
        return workflow == null || policy.get().allows(who, AccessAction.USE, workflow);
    }

    /** The stored workflow {@code toolName} runs, as {@code workflow_<id>} of {@value #WORKFLOW_GROUP}; else null. */
    private static AccessResource.Workflow workflowOf(String toolName, String group) {
        boolean runsOne = WORKFLOW_GROUP.equals(group) && toolName.startsWith(WORKFLOW_PREFIX)
                && toolName.length() > WORKFLOW_PREFIX.length();
        return runsOne ? AccessResource.Workflow.of(toolName.substring(WORKFLOW_PREFIX.length())) : null;
    }

    private AccessPrincipal principalOf(UserId user) {
        // The session's user, with the token groups of the turn's scope where the turn runs for that user.
        return principalResolver.get().principalOf(TokenGroupAttribute.forUser(scope.get(), user));
    }

    private static Map<String, String> groupsByTool(Optional<ToolRegistry> registry) {
        Map<String, String> groups = new HashMap<>();
        registry.ifPresent(found -> found.toolNamesByGroup().forEach((group, names) -> {
            for (String name : names) {
                groups.putIfAbsent(name, group);
            }
        }));
        return groups;
    }
}
