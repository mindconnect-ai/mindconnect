package ai.mindconnect.chatui.ui.controller;

import java.util.Optional;

import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.management.RepositorySessionManagement;
import ai.mindconnect.agent.management.adapter.memory.InMemoryAgentRepository;
import ai.mindconnect.agent.management.domain.ManagedMessage;
import ai.mindconnect.agent.management.port.out.SessionDirectoryPolicy;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.ModelSettings;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.session.adapter.memory.InMemorySessionRepository;
import ai.mindconnect.agent.session.service.DefaultSessionStore;
import ai.mindconnect.agent.session.adapter.memory.InMemorySessionMessageRepository;
import ai.mindconnect.chatui.service.SessionOwnership;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.core.oidc.StandardClaimNames;
import org.springframework.security.oauth2.core.oidc.user.DefaultOidcUser;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The whole of a tool result is downloaded by the chat's owner, and by
 * nobody else; what is no tool result is not handed out this way.
 */
class ToolResultDownloadControllerTest {

    private static final SessionId ALICES = SessionId.of("s1");
    private static final String LONG = "line\n".repeat(50_000);

    private ToolResultDownloadController controller;
    private String question;
    private String result;

    @BeforeEach
    void setUp() {
        var stored = new InMemorySessionRepository(ScopeSupplier.fixed(new Namespace("test")));
        var messages = new InMemorySessionMessageRepository(ScopeSupplier.fixed(new Namespace("test")), java.time.Clock.systemUTC());
        var store = new DefaultSessionStore(stored, messages);
        SessionManagement management = new RepositorySessionManagement(stored, store,
                new InMemoryAgentRepository(ScopeSupplier.fixed(new Namespace("test"))), SessionDirectoryPolicy.unrestricted(),
                List.of(),
                new ai.mindconnect.agent.management.SessionLifecycle(stored, session -> java.util.Optional.empty(), session -> java.util.List.of(),
                request -> { throw new UnsupportedOperationException("no turns here"); }));
        store.create(new Session(ALICES, UserId.of("alice"), Optional.empty(),
                new AgentDefinition("helper", "Helps.", "You help.", ModelSettings.NONE, List.of(), 5, Map.of()),
                Map.of(), Instant.parse("2026-11-01T00:00:00Z")));
        store.append(ALICES, List.of(TurnMessage.user(List.of(new ai.mindconnect.agent.loop.domain.ContentPart.Text("list them"))),
                TurnMessage.toolResult("c1", "bash", LONG, false)));
        List<ManagedMessage> kept = management.messages(ALICES);
        question = kept.get(0).id();
        result = kept.get(1).id();

        PluginRegistry registry = new DefaultPluginRegistry();
        registry.provide(SessionManagement.class, () -> management);
        registry.start();
        controller = new ToolResultDownloadController(registry, new SessionOwnership(registry));
    }

    @Test
    void theOwnerDownloadsTheWholeResultAsAFileNamedAfterTheTool() {
        ResponseEntity<byte[]> response = controller.download(ALICES.value(), result, user("alice"));

        assertThat(response.getStatusCode().value()).isEqualTo(200);
        assertThat(new String(response.getBody(), StandardCharsets.UTF_8)).isEqualTo(LONG);
        assertThat(response.getHeaders().getContentDisposition().isAttachment()).isTrue();
        assertThat(response.getHeaders().getContentDisposition().getFilename()).startsWith("bash-result-").endsWith(".txt");
    }

    @Test
    void someoneElsesResultAndWhatIsNoResultAreNotFound() {
        assertThat(controller.download(ALICES.value(), result, user("bob")).getStatusCode().value()).isEqualTo(404);
        assertThat(controller.download(ALICES.value(), question, user("alice")).getStatusCode().value())
                .isEqualTo(404);
        assertThat(controller.download(ALICES.value(), "nowhere", user("alice")).getStatusCode().value())
                .isEqualTo(404);
    }

    @Test
    void theAddressNamesSessionAndMessage_andThereIsNoneWithoutAnId() {
        assertThat(ToolResultDownloadController.url(SessionId.of("s1"), "m7"))
                .isEqualTo("/chat/api/sessions/s1/tool-results/m7");
        assertThat(ToolResultDownloadController.url(SessionId.of("s1"), null)).isNull();
    }

    private static OidcUser user(String name) {
        Instant now = Instant.parse("2026-11-01T00:00:00Z");
        OidcIdToken token = OidcIdToken.withTokenValue("id").subject("sub-" + name)
                .claim(StandardClaimNames.PREFERRED_USERNAME, name)
                .issuedAt(now).expiresAt(now.plusSeconds(60)).build();
        return new DefaultOidcUser(List.of(new SimpleGrantedAuthority("ROLE_USER")), token,
                StandardClaimNames.PREFERRED_USERNAME);
    }
}
