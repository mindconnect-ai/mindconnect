package ai.mindconnect.mcp.export.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.PermissionEffect;
import ai.mindconnect.agent.loop.domain.PermissionRule;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.ToolOutput;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.session.port.out.PermissionRuleSource;
import ai.mindconnect.agent.tool.domain.ToolCallScope;
import ai.mindconnect.agent.tool.domain.ToolExecution;
import ai.mindconnect.agent.tool.domain.ToolHook;
import ai.mindconnect.agent.tool.domain.ToolRequest;
import ai.mindconnect.agent.tool.port.out.ToolRegistry;
import ai.mindconnect.agent.tool.service.ToolPathConfinement;
import ai.mindconnect.mcp.export.domain.McpExportDefinition;
import ai.mindconnect.mcp.export.domain.McpExportedTool;
import ai.mindconnect.mcp.export.domain.UnknownMcpExportException;
import ai.mindconnect.mcp.export.port.in.McpExportService;
import ai.mindconnect.mcp.export.port.out.McpExportRepository;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * The exports of this process, their tools from its {@link ToolRegistry}. No question reaches the
 * caller: a tool a permission rule denies or makes ask is not there, for the listing and for a call
 * alike, and a tool that answers with a question of its own fails.
 */
public final class LocalMcpExportService implements McpExportService {

    private final McpExportRepository repository;
    private final McpExportCallScope callScope;
    private final PluginRegistry registry;

    private LocalMcpExportService(McpExportRepository repository, McpExportCallScope callScope, PluginRegistry registry) {
        this.repository = repository;
        this.callScope = callScope;
        this.registry = registry;
    }

    /** The service over what {@code registry} holds when a call comes: its exports, tools, rules and hooks. */
    public static LocalMcpExportService in(PluginRegistry registry) {
        return new LocalMcpExportService(registry.get(McpExportRepository.class),
                new McpExportCallScope(() -> registry.get(ScopeSupplier.class).namespace(),
                        () -> registry.find(ToolPathConfinement.class).map(ToolPathConfinement::area)), registry);
    }

    @Override
    public List<McpExportedTool> tools(String exportName, UserId caller) {
        McpExportDefinition export = export(exportName);
        ToolCallScope scope = callScope.of(export, caller);
        List<PermissionRule> rules = rules(scope);
        List<McpExportedTool> exported = new ArrayList<>();
        for (ToolBinding binding : export.tools()) {
            if (runsUnasked(rules, binding)) {
                tool(binding, scope).ifPresent(tool -> exported.add(
                        new McpExportedTool(tool.definition(), binding.needsApproval() || tool.needsApproval())));
            }
        }
        List<ToolDefinition> permitted = registry.run(ToolHook.LISTING, scope,
                listedFor -> exported.stream().map(McpExportedTool::definition).toList());
        return exported.stream().filter(tool -> permitted.contains(tool.definition())).toList();
    }

    @Override
    public ToolOutput.Completed call(String exportName, UserId caller, ToolCall call) {
        McpExportDefinition export = export(exportName);
        ToolCallScope scope = callScope.of(export, caller);
        Optional<ToolBinding> binding = export.tools().stream()
                .filter(bound -> bound.name().equals(call.toolName())).findFirst()
                .filter(bound -> runsUnasked(rules(scope), bound));
        Optional<Tool> tool = binding.flatMap(bound -> tool(bound, scope));
        if (tool.isEmpty()) {
            return failed(call.toolName() + " is not a tool of " + export.name());
        }
        ToolOutput output = registry.run(ToolHook.CALL, new ToolExecution(call, binding.get(), scope),
                execution -> tool.get().execute(execution.call()));
        return output instanceof ToolOutput.Completed completed ? completed
                : failed(call.toolName() + " asks back, which a call over MCP cannot answer");
    }

    private static ToolOutput.Completed failed(String why) {
        return new ToolOutput.Completed("Error: " + why, true);
    }

    private McpExportDefinition export(String name) {
        return repository.findByName(name).orElseThrow(() -> new UnknownMcpExportException(name));
    }

    private Optional<Tool> tool(ToolBinding binding, ToolCallScope scope) {
        return registry.get(ToolRegistry.class).resolve(new ToolRequest(binding, Optional.of(scope)));
    }

    private List<PermissionRule> rules(ToolCallScope scope) {
        return registry.all(PermissionRuleSource.class).stream()
                .flatMap(source -> source.rules(scope.userId(), scope.directories()).stream()).toList();
    }

    /** Whether no rule denies the tool or makes it ask: a rule names the tool, never the binding's name. */
    private static boolean runsUnasked(List<PermissionRule> rules, ToolBinding binding) {
        return rules.stream().noneMatch(rule -> rule.covers(binding.toolName())
                && rule.effect() != PermissionEffect.ALLOW);
    }
}
