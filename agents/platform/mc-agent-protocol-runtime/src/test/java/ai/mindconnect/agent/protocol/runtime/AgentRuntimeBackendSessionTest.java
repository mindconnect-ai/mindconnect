package ai.mindconnect.agent.protocol.runtime;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.agent.protocol.Session;

/** A session read through the protocol says whether its agent changed since the session began. */
class AgentRuntimeBackendSessionTest {

    @Test
    void a_session_read_tells_whether_its_agent_changed_or_is_gone() {
        try (BackendFixture fixture = new BackendFixture(List.of())) {
            ManagedAgent agent = fixture.agent(AgentDefinition.builder()
                    .name("helper")
                    .description("Helps.")
                    .instructions("You help.")
                    .model("any")
                    .build());
            AgentRuntimeBackend backend = fixture.backend(() -> UserId.of("alice"));
            Session session = backend.sessions().open("helper");
            assertThat(session.agentOutdated()).isNull();

            AgentManagement agents = fixture.registry().get(AgentManagement.class);
            agents.update(agent.id(), agent.version(), stored -> stored.withDefinition(
                    stored.definition().toBuilder().instructions("You help more.").build()));
            assertThat(backend.sessions().get(session.id()).orElseThrow().agentOutdated()).isEqualTo("AGENT_CHANGED");

            agents.delete(agent.id());
            assertThat(backend.sessions().get(session.id()).orElseThrow())
                    .satisfies(read -> assertThat(read.agentOutdated()).isEqualTo("AGENT_DELETED"))
                    .satisfies(read -> assertThat(read.agentName()).isEqualTo("helper"));
        }
    }
}
