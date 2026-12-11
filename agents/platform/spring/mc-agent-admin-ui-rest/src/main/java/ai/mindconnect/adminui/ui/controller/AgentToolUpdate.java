package ai.mindconnect.adminui.ui.controller;

import ai.mindconnect.adminui.ui.service.AgentDetailView;
import java.util.List;
import java.util.Optional;
import java.util.function.UnaryOperator;

import ai.mindconnect.adminui.ui.view.AgentSetting;
import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.common.DomainException;
import ai.mindconnect.common.StaleVersionException;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.ui.model.UiPatch;

/**
 * Changes the tools of an agent as stored now; a tool added meanwhile is never dropped.
 *
 * @param pathRule which path overrides a tool may be saved with
 */
record AgentToolUpdate(AgentManagement agentManagement, AgentDetailView detail, ToolPathRule pathRule) {

    static AgentToolUpdate of(PluginRegistry registry, AgentDetailView detail) {
        return new AgentToolUpdate(registry.get(AgentManagement.class), detail, new ToolPathRule(registry));
    }

    /** The toast that refuses saving {@code tool}; empty when it may be saved. */
    Optional<UiPatch> refusal(ToolBinding tool) {
        return pathRule.refusal(tool);
    }

    /** How often a change is made again when another save came in between. */
    private static final int ATTEMPTS = 3;

    /** @param change may run more than once: again on the agent somebody saved in between */
    ManagedAgent update(AgentId id, UnaryOperator<List<ToolBinding>> change) {
        for (int attempt = 1; ; attempt++) {
            ManagedAgent read = agentManagement.findAgentById(id).orElseThrow(() -> DomainException.notFound("Agent", id.value()));
            try {
                return agentManagement.update(id, read.version(), stored ->
                        AgentSetting.withTools(stored, change.apply(AgentSetting.tools(stored)), detail.derivedTools()));
            } catch (StaleVersionException e) {
                if (attempt >= ATTEMPTS) throw e;
            }
        }
    }
}
