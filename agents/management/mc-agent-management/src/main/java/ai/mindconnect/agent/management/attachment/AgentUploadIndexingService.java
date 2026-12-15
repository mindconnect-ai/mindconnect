package ai.mindconnect.agent.management.attachment;

import ai.mindconnect.agent.management.attachment.SessionAttachmentService.Indexing;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * The indexing an upload gets, for {@link DefaultSessionAttachmentService}: an explicit {@link Indexing#NONE} or
 * {@link Indexing#SEARCH_INDEX} as chosen, {@link Indexing#AS_AGENT} as the session's stored agent says for the uploads
 * to its chats. The agent is read as the system: what it says is a setting, not content handed to the caller. A
 * session whose agent is gone, or that has none, is not indexed.
 */
final class AgentUploadIndexingService {

    private final PluginRegistry registry;

    AgentUploadIndexingService(PluginRegistry registry) {
        this.registry = registry;
    }

    Indexing resolve(Indexing chosen, ManagedSession session) {
        if (chosen != Indexing.AS_AGENT) {
            return chosen;
        }
        ScopeSupplier scope = registry.find(ScopeSupplier.class).orElseGet(ScopeSupplier::local);
        return session.agentId()
                .flatMap(agentId -> scope.callAsSystem(() -> registry.get(AgentManagement.class).findAgentById(agentId)))
                .map(agent -> Indexing.ofAgent(agent.definition().metadata()))
                .orElse(Indexing.NONE);
    }
}
