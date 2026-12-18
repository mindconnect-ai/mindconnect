package ai.mindconnect.agent.admin;

import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.domain.SessionAgent;
import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.scope.ThreadBoundScopeSupplier;
import ai.mindconnect.agent.session.port.out.SessionStore;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * The chat page, which the admin UI's session view is too, over a chat whose stored agent changed since
 * the chat began: a hint says so and offers a new session with the history on the agent as it is now.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "mindconnect.encryption.secret-key=test-key-32-characters-long-abcd",
        "mindconnect.auth.enabled=false",
        // On all interfaces, a process listening on 127.0.0.1 with the same port would get the requests.
        "server.address=127.0.0.1"
})
class AgentChangedNoticeTest {

    /** With authentication off, every request runs as the dev user. */
    private static final UserId DEV_USER = UserId.of("mc_user");

    @DynamicPropertySource
    static void tempDataDir(DynamicPropertyRegistry registry) {
        try {
            var dir = Files.createTempDirectory("mc-agent-notice-test");
            registry.add("mindconnect.data.base-dir", dir::toString);
            registry.add("mindconnect.tools.base-dir", dir::toString);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Autowired TestRestTemplate rest;
    AgentManagement agents;
    SessionManagement sessions;
    @Autowired PluginRegistry registry;
    @Autowired ThreadBoundScopeSupplier scope;

    @Autowired
    void askTheRuntime(LocalManagementRuntime runtime) {
        agents = runtime.agentManagement();
        sessions = runtime.sessionManagement();
    }

    @Test
    void the_hint_shows_once_the_agent_changed_and_its_action_starts_a_session_with_the_history_on_the_agent_now()
            throws Exception {
        scope.callIn(Scope.local(), () -> {
            ManagedAgent agent = agents.create(ManagedAgent.of(
                    AgentDefinition.of("notice-test", "any")
                            .withDescription("Tests.")
                            .withInstructions("First instructions.")));
            ManagedSession chat = sessions.createSession(agent.sessionSpec(DEV_USER));
            registry.get(SessionStore.class).append(chat.id(), List.of(TurnMessage.user("Hello.").inTurn(TurnId.of("t1")),
                    TurnMessage.assistant("Hi.").inTurn(TurnId.of("t1"))));
            assertThat(page(chat)).doesNotContain("chat-agent-notice");

            agents.update(agent.id(), agent.version(), stored -> stored.withDefinition(
                    stored.definition().withInstructions("Second instructions.")));
            assertThat(page(chat)).contains("chat-agent-notice", "has changed since this session began",
                    "/fork-on-current-agent");

            ResponseEntity<String> started = rest.postForEntity(
                    "/chat/sessions/" + chat.id().value() + "/fork-on-current-agent", null, String.class);

            assertThat(started.getStatusCode().is2xxSuccessful()).isTrue();
            ManagedSession fork = sessions.getSessions(DEV_USER, agent.id()).stream()
                    .filter(session -> !session.id().equals(chat.id())).findFirst().orElseThrow();
            assertThat(started.getBody()).contains("/chat/sessions/" + fork.id().value())
                    .doesNotContain("chat-agent-notice");
            assertThat(sessions.getMessages(fork.id())).extracting(message -> message.message().text())
                    .containsExactly("Hello.", "Hi.");
            assertThat(fork.agent().map(SessionAgent::definition).map(AgentDefinition::instructions))
                    .contains("Second instructions.");
            assertThat(sessions.findAgent(chat.id()).map(AgentDefinition::instructions))
                    .as("the chat itself stays as it began").contains("First instructions.");
            return null;
        });
    }

    private String page(ManagedSession chat) {
        ResponseEntity<String> response = rest.getForEntity("/chat/sessions/" + chat.id().value(), String.class);
        assertThat(response.getStatusCode().is2xxSuccessful()).as("%s", response.getBody()).isTrue();
        return response.getBody();
    }
}
