package ai.mindconnect.agent.api.service;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;

/** A chat is opened on a stored agent; one that does not exist opens nothing. */
class SessionStarterTest {

    @Test
    void an_agent_that_does_not_exist_is_refused_and_no_session_is_opened() {
        AgentManagement agents = mock(AgentManagement.class);
        SessionManagement sessions = mock(SessionManagement.class);
        PluginRegistry registry = new DefaultPluginRegistry();
        registry.provide(AgentManagement.class, () -> agents);
        registry.provide(SessionManagement.class, () -> sessions);
        registry.start();
        org.mockito.Mockito.when(agents.findAgentById(AgentId.of("unknown"))).thenReturn(Optional.empty());

        assertThatThrownBy(() -> new SessionStarter(registry).startSession(AgentId.of("unknown"), UserId.of("ada"), null, null, List.of()))
                .isInstanceOf(IllegalArgumentException.class);
        verifyNoInteractions(sessions);
    }
}
