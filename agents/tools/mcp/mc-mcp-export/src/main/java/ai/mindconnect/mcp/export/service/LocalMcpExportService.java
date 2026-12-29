package ai.mindconnect.mcp.export.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.PermissionEffect;
import ai.mindconnect.agent.loop.domain.PermissionRule;
import ai.mindconnect.agent.loop.domain.SessionDirectories;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.ToolOutput;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.session.port.out.PermissionRuleSource;
import ai.mindconnect.agent.tool.domain.ToolCallScope;
import ai.mindconnect.agent.tool.domain.ToolExecution;
import ai.mindconnect.agent.tool.domain.ToolHook;
import ai.mindconnect.agent.tool.domain.ToolRequest;
import ai.mindconnect.agent.tool.port.out.ToolRegistry;
import ai.mindconnect.mcp.export.domain.McpExportDefinition;
import ai.mindconnect.mcp.export.domain.McpExportedTool;
import ai.mindconnect.mcp.export.port.in.McpExportService;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * The exports of this process, their tools from its {@link ToolRegistry}. No question reaches the
 * caller: a tool a permission rule denies or makes ask is not there, for the listing and for a call
 * alike, and a tool that answers with a question of its own fails.
 */
public final class LocalMcpExportService implements McpExportService {

    private static final Logger log = LoggerFactory.getLogger(LocalMcpExportService.class);

    private final McpExportAccess access;
    private final McpExportCallScope callScope;
    private final McpExportToolPolicy policy;
    private final PluginRegistry registry;

    private LocalMcpExportService(McpExportAccess access, McpExportCallScope callScope, McpExportToolPolicy policy,
                                  PluginRegistry registry) {
        this.policy = policy;
        this.access = access;
        this.callScope = callScope;
        this.registry = registry;
    }

    /** The service over what {@code registry} holds when a call comes: its exports, tools, rules and hooks. */
    public static LocalMcpExportService in(PluginRegistry registry) {
        return new LocalMcpExportService(new McpExportAccess(registry), McpExportCallScope.in(registry),
                new McpExportToolPolicy(() -> registry.get(ToolRegistry.class)), registry);
    }

    @Override
    public List<McpExportedTool> tools(String exportName, UserId caller) {
        McpExportDefinition export = access.usableBy(caller, exportName);
        ToolCallScope scope = callScope.of(export, caller);
        List<PermissionRule> rules = rules(scope);
        List<McpExportedTool> exported = new ArrayList<>();
        // What the hooks of the listing read: each tool under its own name, whatever name the export offers it under.
        List<ToolDefinition> byToolName = new ArrayList<>();
        try {
            for (ToolBinding binding : served(export)) {
                if (runsUnasked(rules, binding)) {
                    tool(binding, scope).ifPresent(tool -> {
                        ToolDefinition offered = tool.definition();
                        exported.add(new McpExportedTool(offered, binding.needsApproval() || tool.needsApproval()));
                        byToolName.add(new ToolDefinition(binding.toolName(), offered.description(),
                                offered.parametersSchema()));
                    });
                }
            }
        } finally {
            release(scope);
        }
        List<ToolDefinition> permitted = registry.run(ToolHook.LISTING, scope, listedFor -> List.copyOf(byToolName));
        List<McpExportedTool> listed = new ArrayList<>();
        for (int i = 0; i < exported.size(); i++) {
            if (permitted.contains(byToolName.get(i))) {
                listed.add(exported.get(i));
            }
        }
        return List.copyOf(listed);
    }

    @Override
    public ToolOutput.Completed call(String exportName, UserId caller, ToolCall call) {
        McpExportDefinition export = access.usableBy(caller, exportName);
        ToolCallScope scope = callScope.of(export, caller);
        Optional<ToolBinding> binding = served(export).stream()
                .filter(bound -> bound.name().equals(call.toolName())).findFirst()
                .filter(bound -> runsUnasked(rules(scope), bound));
        try {
            Optional<Tool> tool = binding.flatMap(bound -> tool(bound, scope));
            if (tool.isEmpty()) {
                return failed(call.toolName() + " is not a tool of " + export.name());
            }
            ToolOutput output = registry.run(ToolHook.CALL, new ToolExecution(call, binding.get(), scope),
                    execution -> tool.get().execute(execution.call()));
            return output instanceof ToolOutput.Completed completed ? completed
                    : failed(call.toolName() + " asks back, which a call over MCP cannot answer");
        } catch (RuntimeException e) {
            // A tool that throws answers as a failed call, as in a turn: the client reads the error and goes on.
            log.warn("MCP export '{}': {} failed", export.name(), call.toolName(), e);
            return failed(e.getMessage());
        } finally {
            release(scope);
        }
    }

    /**
     * Lets go of what the tools hold in memory for the call, such as a started container: no session
     * ends for a caller over MCP, so nobody else would. What they wrote into the workspace stays.
     */
    private void release(ToolCallScope scope) {
        scope.sessionId().ifPresent(registry.get(ToolRegistry.class)::releaseSession);
    }

    private static ToolOutput.Completed failed(String why) {
        return new ToolOutput.Completed("Error: " + why, true);
    }

    private List<ToolBinding> served(McpExportDefinition export) {
        return export.tools().stream().flatMap(binding -> policy.served(export, binding).stream()).toList();
    }

    private Optional<Tool> tool(ToolBinding binding, ToolCallScope scope) {
        return registry.get(ToolRegistry.class).resolve(new ToolRequest(binding, Optional.of(scope)));
    }

    /**
     * The rules for the caller, asked without a directory: a workspace is no project, and rules read
     * from where the export's own tools write would let one caller take tools from the others.
     */
    private List<PermissionRule> rules(ToolCallScope scope) {
        return registry.all(PermissionRuleSource.class).stream()
                .flatMap(source -> source.rules(scope.userId(), SessionDirectories.NONE).stream()).toList();
    }

    /** Whether no rule denies the tool or makes it ask: a rule names the tool, never the binding's name. */
    private static boolean runsUnasked(List<PermissionRule> rules, ToolBinding binding) {
        return rules.stream().noneMatch(rule -> rule.covers(binding.toolName())
                && rule.effect() != PermissionEffect.ALLOW);
    }
}
