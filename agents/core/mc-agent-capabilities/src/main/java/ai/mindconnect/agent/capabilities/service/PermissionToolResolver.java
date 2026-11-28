package ai.mindconnect.agent.capabilities.service;

import java.util.List;
import java.util.Optional;

import ai.mindconnect.agent.capabilities.domain.PermissionEffect;
import ai.mindconnect.agent.capabilities.domain.PermissionRule;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.loop.port.out.ToolResolver;

/**
 * Tools under rules: a tool a rule denies is neither offered nor run, a call
 * of one a rule asks about waits for a person before it runs, and a tool no
 * rule covers runs — the program chose its tools itself. The rules are the
 * ones a session reads from its settings, written here in code.
 */
public final class PermissionToolResolver implements ToolResolver {

    private final ToolResolver toolResolver;
    private final List<PermissionRule> rule;

    /** @param rule asked in order, the first that covers a tool deciding */
    public PermissionToolResolver(ToolResolver toolResolver, PermissionRule... rule) {
        this.toolResolver = toolResolver;
        this.rule = List.of(rule);
    }

    @Override
    public List<ToolDefinition> tools() {
        return toolResolver.tools().stream().filter(tool -> effect(tool.name()) != PermissionEffect.DENY).toList();
    }

    @Override
    public Optional<Tool> resolve(String name) {
        return effect(name) == PermissionEffect.DENY ? Optional.empty() : toolResolver.resolve(name);
    }

    @Override
    public String instructions() {
        return toolResolver.instructions();
    }

    @Override
    public boolean needsApproval(ToolCall call) {
        return effect(call.toolName()) == PermissionEffect.ASK || toolResolver.needsApproval(call);
    }

    private PermissionEffect effect(String toolName) {
        return PermissionRule.effectOf(rule, toolName, PermissionEffect.ALLOW);
    }
}
