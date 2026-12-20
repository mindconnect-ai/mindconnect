package ai.mindconnect.agent.management.builder;

import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;

/** The stored agents of the tests, by the names they were created under. */
final class StoredAgents {

    private StoredAgents() {
    }

    /** The id of the stored agent {@code runtime} finds by that name; one it does not find gets an id nobody has. */
    static AgentId named(ManagementRuntime runtime, String name) {
        return runtime.agentManagement().findAgentByName(name).map(ManagedAgent::id)
                .orElseGet(() -> AgentId.of("no-agent-" + name));
    }
}
