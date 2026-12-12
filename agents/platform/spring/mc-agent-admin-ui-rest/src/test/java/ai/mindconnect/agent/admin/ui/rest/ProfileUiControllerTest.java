package ai.mindconnect.agent.admin.ui.rest;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.admin.service.NamespaceMembers;
import ai.mindconnect.agent.admin.service.NamespaceSeeding;
import ai.mindconnect.agent.admin.setup.ToolConnections;
import ai.mindconnect.agent.admin.setup.UserTools;
import ai.mindconnect.agent.admin.ui.service.ApiTokenUiService;
import ai.mindconnect.agent.admin.ui.service.ConnectionUiService;
import ai.mindconnect.agent.admin.ui.service.NamespaceOffer;
import ai.mindconnect.agent.admin.ui.service.ProfileNamespaceUiService;
import ai.mindconnect.agent.admin.ui.service.ProfileUiService;
import ai.mindconnect.agent.admin.ui.service.TestAccess;
import ai.mindconnect.agent.admin.ui.service.UserMemoryUiService;
import ai.mindconnect.agent.admin.ui.service.UserToolUiService;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.starter.namespace.HostNamespaces;
import ai.mindconnect.agent.starter.namespace.NamespaceSelection;
import ai.mindconnect.agent.tool.port.out.ToolRegistry;
import ai.mindconnect.agent.tool.port.out.ToolRepository;
import ai.mindconnect.agent.tool.port.out.UserTimeZone;
import ai.mindconnect.credentials.port.in.ConnectionService;
import ai.mindconnect.namespace.adapter.memory.InMemoryNamespaceRepository;
import ai.mindconnect.namespace.domain.NamespaceRole;
import ai.mindconnect.namespace.port.in.NamespaceService;
import ai.mindconnect.namespace.service.DefaultNamespaceService;
import ai.mindconnect.user.adapter.memory.InMemoryApiTokenRepository;
import ai.mindconnect.user.adapter.memory.InMemoryUserRepository;
import ai.mindconnect.user.port.in.UserService;
import ai.mindconnect.user.port.in.UserToolService;
import ai.mindconnect.user.service.DefaultApiTokenService;
import ai.mindconnect.user.service.DefaultUserService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.core.oidc.StandardClaimNames;
import org.springframework.security.oauth2.core.oidc.user.DefaultOidcUser;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * What of the profile is the web layer's: the page shows the name and address the sign-in gave, and leaving the
 * namespace one works in enters the default one into this browser session too, as on the namespaces screen.
 */
class ProfileUiControllerTest {

    private static final Instant NOW = Instant.parse("2026-09-11T12:00:00Z");
    private static final Namespace ACME = new Namespace("acme");

    private final UserService users = new DefaultUserService(new InMemoryUserRepository());
    private final NamespaceService namespaces = new DefaultNamespaceService(new InMemoryNamespaceRepository(),
            Namespace.DEFAULT);

    private ProfileUiController controller(Namespace current) {
        StaticListableBeanFactory none = new StaticListableBeanFactory();
        ToolConnections connections = new ToolConnections(none.getBeanProvider(ToolRegistry.class),
                none.getBeanProvider(ConnectionService.class), null);
        UserTools userTools = new UserTools(none.getBeanProvider(ToolRegistry.class),
                none.getBeanProvider(UserToolService.class), connections, none.getBeanProvider(ToolRepository.class));
        NamespaceOffer offer = new NamespaceOffer(namespaces, HostNamespaces.none(), ScopeSupplier.fixed(current),
                () -> null);
        ProfileUiService profile = new ProfileUiService(users, offer,
                new ApiTokenUiService(new DefaultApiTokenService(new InMemoryApiTokenRepository(),
                        Clock.fixed(NOW, ZoneOffset.UTC)), Clock.fixed(NOW, ZoneOffset.UTC), () -> "https://<host>", true),
                new ConnectionUiService(connections), new UserToolUiService(userTools),
                new UserMemoryUiService(Optional::empty, Optional::empty), UserTimeZone.system());
        ProfileNamespaceUiService profileNamespaces = new ProfileNamespaceUiService(namespaces,
                new NamespaceMembers(namespaces, users, TestAccess.runtime(namespaces),
                        none.getBeanProvider(NamespaceSeeding.class)), offer, users);
        return new ProfileUiController(profile, profileNamespaces);
    }

    @Test
    void thePageShowsWhatTheSignInGave() throws Exception {
        String page = json(controller(Namespace.DEFAULT).profile(UserId.of("alice"), principal("alice"), null, null));

        assertThat(page).contains("Alice Example").contains("alice@example.test");
        assertThat(json(controller(Namespace.DEFAULT).profile(UserId.of("alice"), null, null, null)))
                .as("signed in without an OIDC principal").contains("\"profile-tab-account\"");
    }

    @Test
    void leavingTheNamespaceYouAreInSendsYouToTheDefaultOne() {
        namespaces.create("acme", null, UserId.of("alice"));
        namespaces.invite(ACME, UserId.of("alice"), namespaces.address("bob"), NamespaceRole.USER);
        users.selectNamespace(UserId.of("bob"), ACME);

        MockHttpServletRequest request = new MockHttpServletRequest();
        ResponseEntity<Object> answer = controller(ACME).leave(UserId.of("bob"), "acme", request);

        assertThat(answer.getStatusCode().value()).isEqualTo(303);
        assertThat(answer.getHeaders().getLocation()).isEqualTo(NamespaceUiController.AFTER_SWITCH);
        assertThat(users.activeNamespace(UserId.of("bob"))).contains(Namespace.DEFAULT);
        assertThat(NamespaceSelection.selected(request)).as("this browser session too, as on the namespaces screen")
                .contains(Namespace.DEFAULT);
    }

    @Test
    void leavingOrDeletingAnotherNamespaceAnswersAPatch_andARefusalToo() throws Exception {
        namespaces.create("acme", null, UserId.of("alice"));
        namespaces.invite(ACME, UserId.of("alice"), namespaces.address("bob"), NamespaceRole.USER);
        MockHttpServletRequest request = new MockHttpServletRequest();

        ResponseEntity<Object> refused = controller(Namespace.DEFAULT).delete(UserId.of("bob"), "acme", request);
        ResponseEntity<Object> deleted = controller(Namespace.DEFAULT).delete(UserId.of("alice"), "acme", request);

        assertThat(refused.getStatusCode().value()).isEqualTo(200);
        assertThat(json(refused.getBody())).contains("Not deleted");
        assertThat(deleted.getStatusCode().value()).isEqualTo(200);
        assertThat(json(deleted.getBody())).contains("Deleted");
        assertThat(NamespaceSelection.selected(request)).isEmpty();
    }

    private static OidcUser principal(String name) {
        OidcIdToken idToken = OidcIdToken.withTokenValue("id").subject("sub-" + name)
                .claim(StandardClaimNames.PREFERRED_USERNAME, name)
                .claim(StandardClaimNames.NAME, "Alice Example")
                .claim(StandardClaimNames.EMAIL, name + "@example.test")
                .issuedAt(NOW).expiresAt(NOW.plusSeconds(60)).build();
        return new DefaultOidcUser(AuthorityUtils.createAuthorityList("ROLE_USER"), idToken);
    }

    private static String json(Object node) throws Exception {
        return new ObjectMapper().findAndRegisterModules().writeValueAsString(node);
    }
}
