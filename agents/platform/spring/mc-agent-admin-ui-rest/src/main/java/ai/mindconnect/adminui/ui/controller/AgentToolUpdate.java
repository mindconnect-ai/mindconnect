package ai.mindconnect.adminui.ui.controller;

import java.util.List;
import java.util.function.UnaryOperator;

import ai.mindconnect.adminui.ui.view.AgentSetting;
import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.common.DomainException;
import ai.mindconnect.common.StaleVersionException;

/** Changes the tools of an agent as stored now; a tool added meanwhile is never dropped. */
record AgentToolUpdate(AgentManagement agentManagement, AgentDetailView detail) {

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
