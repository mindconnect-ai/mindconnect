package ai.mindconnect.agent.admin.ui.rest;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.admin.RegistryRuntime;
import ai.mindconnect.agent.tool.service.DefaultUserToolCatalogue;
import ai.mindconnect.agent.tool.service.UserToolCatalogue;
import ai.mindconnect.agent.tool.service.UserToolPolicy;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.agent.admin.ui.profile.ApiTokenUiService;
import ai.mindconnect.agent.admin.ui.profile.ConnectionUiService;
import ai.mindconnect.agent.admin.ui.namespace.NamespaceOffer;
import ai.mindconnect.agent.admin.ui.profile.ProfileUiService;
import ai.mindconnect.agent.admin.ui.profile.UserMemoryUiService;
import ai.mindconnect.agent.admin.ui.profile.UserToolUiService;
import ai.mindconnect.agent.admin.ui.route.ProfileRoutes;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.starter.namespace.HostNamespaceResolver;
import ai.mindconnect.agent.tool.port.out.UserTimeZone;
import ai.mindconnect.namespace.adapter.memory.InMemoryNamespaceRepository;
import ai.mindconnect.namespace.port.in.NamespaceService;
import ai.mindconnect.namespace.service.DefaultNamespaceService;
import ai.mindconnect.ui.endpoint.UiRequest;
import ai.mindconnect.user.adapter.memory.InMemoryApiTokenRepository;
import ai.mindconnect.user.adapter.memory.InMemoryUserRepository;
import ai.mindconnect.user.port.in.UserService;
import ai.mindconnect.user.service.DefaultApiTokenService;
import ai.mindconnect.user.service.DefaultUserService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.core.oidc.StandardClaimNames;
import org.springframework.security.oauth2.core.oidc.user.DefaultOidcUser;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;

/** Profile screen, web side: the page shows the name and address the sign-in gave. */
class ProfileSignInTest {

    private static final Instant NOW = Instant.parse("2026-09-11T12:00:00Z");

    private final InMemoryUserRepository userStore = new InMemoryUserRepository();
    private final UserService users = new DefaultUserService(userStore);
    private final NamespaceService namespaces = new DefaultNamespaceService(new InMemoryNamespaceRepository(),
            Namespace.DEFAULT);

    private ProfileUiService profile() {
        LocalManagementRuntime noToolsInstalled = RegistryRuntime.offering(UserToolCatalogue.class,
                new DefaultUserToolCatalogue(java.util.Optional::empty, UserToolPolicy.of(java.util.Optional::empty)));
        NamespaceOffer offer = new NamespaceOffer(namespaces, HostNamespaceResolver.none(),
                ScopeSupplier.withHome(Namespace.DEFAULT), () -> null);
        return new ProfileUiService(users, offer,
                new ApiTokenUiService(new DefaultApiTokenService(new InMemoryApiTokenRepository(),
                        Clock.fixed(NOW, ZoneOffset.UTC)), Clock.fixed(NOW, ZoneOffset.UTC), () -> "https://<host>", true),
                new ConnectionUiService(noToolsInstalled), new UserToolUiService(noToolsInstalled),
                new UserMemoryUiService(noToolsInstalled), UserTimeZone.system());
    }

    @Test
    void thePageShowsWhatTheSignInGave() throws Exception {
        MockHttpServletRequest http = new MockHttpServletRequest();
        http.setUserPrincipal(new TestingAuthenticationToken(principal("alice"), null));
        UiRequest.Builder request = UiRequest.of(ProfileRoutes.PAGE);
        new AdminUiConfig().formTokenAndSignInOfTheRequest().customize(http, request);
        UiRequest signedIn = request.build();

        String page = json(profile().page(UserId.of("alice"), signedIn.value(ProfileUiService.SIGN_IN_NAME, String.class),
                signedIn.value(ProfileUiService.SIGN_IN_EMAIL, String.class), null, null));

        assertThat(page).contains("Alice Example").contains("alice@example.test");
        assertThat(json(profile().page(UserId.of("alice"), null, null, null, null)))
                .as("signed in without an OIDC principal").contains("\"profile-tab-account\"");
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
