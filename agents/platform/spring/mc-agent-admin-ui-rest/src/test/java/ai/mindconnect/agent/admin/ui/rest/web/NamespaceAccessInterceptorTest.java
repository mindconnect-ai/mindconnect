package ai.mindconnect.agent.admin.ui.rest.web;

import ai.mindconnect.agent.admin.ui.shell.UserStream;
import ai.mindconnect.namespace.service.DefaultNamespaceService;
import ai.mindconnect.namespace.domain.Email;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.namespace.adapter.memory.InMemoryNamespaceRepository;
import ai.mindconnect.namespace.domain.NamespaceRole;
import ai.mindconnect.namespace.port.in.NamespaceService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.core.oidc.StandardClaimNames;
import org.springframework.security.oauth2.core.oidc.user.DefaultOidcUser;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The second line under the roles. The first two tests are the contract; the
 * long lists below are the point of a list of what is open — every route a
 * user may reach is written down, and adding one without noticing shows up
 * here.
 */
class NamespaceAccessInterceptorTest {

    private static final Instant NOW = Instant.parse("2026-09-17T12:00:00Z");
    private static final Namespace ACME = new Namespace("acme");
    private static final UserId DAVID = UserId.of("david");
    private static final UserId ALICE = UserId.of("alice");

    private final InMemoryNamespaceRepository store = new InMemoryNamespaceRepository();
    private final NamespaceService namespaces = new DefaultNamespaceService(store, Namespace.DEFAULT,
            Clock.fixed(NOW, ZoneOffset.UTC), List.of(),
            id -> Optional.of(Email.of(id.value() + "@acme.example")), "acme.example", List.of());
    private final NamespaceAccessInterceptor interceptor =
            new NamespaceAccessInterceptor(namespaces, ScopeSupplier.withHome(Scope.of(ACME, DAVID)), path -> false);

    NamespaceAccessInterceptorTest() {
        namespaces.create("acme", "ACME", DAVID);
        namespaces.invite(ACME, DAVID, Email.of("alice@acme.example"), NamespaceRole.USER);
    }

    @AfterEach
    void clearContext() {
        SecurityContextHolder.clearContext();
    }

    private void signedIn(UserId user) {
        OidcIdToken token = OidcIdToken.withTokenValue("id").subject("sub-" + user.value())
                .claim(StandardClaimNames.PREFERRED_USERNAME, user.value())
                .issuedAt(NOW).expiresAt(NOW.plusSeconds(60)).build();
        DefaultOidcUser principal = new DefaultOidcUser(AuthorityUtils.createAuthorityList("ROLE_USER"), token);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, "n/a", principal.getAuthorities()));
    }

    private MockHttpServletResponse call(String path) throws Exception {
        return call("GET", path);
    }

    private MockHttpServletResponse call(String method, String path) throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();
        interceptor.preHandle(new MockHttpServletRequest(method, path), response, new Object());
        return response;
    }

    private boolean allowed(String path) throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();
        return interceptor.preHandle(new MockHttpServletRequest("GET", path), response, new Object());
    }

    @Test
    void anAdminOfTheNamespaceReachesEverything() throws Exception {
        signedIn(DAVID);

        for (String path : List.of("/admin/agents", "/admin/agents", "/workflow-admin",
                "/admin/llm-configs", "/admin/vector-stores", "/mcp-gateway", "/admin/api-explorer")) {
            assertThat(allowed(path)).as(path).isTrue();
        }
    }

    @Test
    void aUserOfTheNamespaceIsTurnedAwayFromWhatShapesIt() throws Exception {
        signedIn(ALICE);

        for (String path : List.of("/admin/agents", "/admin/agents", "/admin/agents/new",
                "/workflow-admin", "/workflow-admin/wf-1/run", "/admin/llm-configs",
                "/admin/skills", "/admin/tools", "/admin/vector-stores", "/mcp-gateway",
                "/admin/api-explorer", "/registry", "/admin/initial-data-updates", "/admin/extensions",
                "/api/llm-configs", "/api/skills", "/api/vector-stores", "/api/transcriptions",
                "/api/workflows", "/api/workflow-instances")) {
            MockHttpServletResponse response = call(path);
            assertThat(response.getStatus()).as(path).isEqualTo(403);
            assertThat(response.getErrorMessage()).as(path).contains("Only an admin of 'acme'");
        }
    }

    @Test
    void anOpenPathOpensOnlyItselfAndWhatLiesBelowIt() throws Exception {
        signedIn(ALICE);

        for (String path : List.of("/chatx", "/admin/profilex", "/loginx", "/admin/chat", "/admin/messages/42")) {
            assertThat(call(path).getStatus()).as(path).isEqualTo(403);
        }
    }

    @Test
    void whatAUserIsHereForStaysOpen() throws Exception {
        signedIn(ALICE);

        for (String path : List.of("/", "/chat", "/chat/abc",
                "/admin/sessions",
                "/admin/profile", "/admin/profile/environment", "/admin/namespaces",
                "/admin/namespaces/switch/acme", "/admin/about",
                "/admin/logout", "/no-access", "/css/app.css", "/js/app.js", "/sui/sui.css",
                "/branding/erni.css", "/favicon.ico",
                "/api/sessions", "/api/sessions/s-1/chat", "/api/users/alice/stream", "/api/directories",
                "/api/files", "/v1/responses", "/v1/responses/r-1", "/v1/files")) {
            assertThat(allowed(path)).as(path).isTrue();
        }
    }

    @Test
    void whatTheProfileKeepsForTheUserAloneStaysOpen() throws Exception {
        signedIn(ALICE);

        for (String path : List.of("/admin/connections/imap/new", "/admin/connections/c-1/edit",
                "/admin/connections/add/imap", "/admin/connections/c-1/test",
                "/admin/oauth/authorize/google-mail", "/admin/oauth/callback",
                "/admin/user-tools/new", "/admin/user-tools/add/web_search",
                "/admin/user-tools/t-1/toggle", "/admin/notifications",
                "/admin/notifications/n-1/dismiss", "/admin/notifications/dismiss-all",
                "/admin/profile/memory/abc", "/api/memories", "/api/memories/role")) {
            assertThat(allowed(path)).as(path).isTrue();
        }
        assertThat(NamespaceAccessInterceptor.isOpen("GET", "/admin/oauth-providers"))
                .as("only the sign-in's own two routes, not a screen that merely starts with the name")
                .isFalse();
    }

    @Test
    void theRestApiOpensWhatChatsOverOnesOwnSessions_aTokenCarriesItsOwnersRights() throws Exception {
        signedIn(ALICE);

        assertThat(call("POST", "/api/sessions").getStatus()).isEqualTo(200);
        assertThat(call("POST", "/api/sessions/s-1/chat").getStatus()).isEqualTo(200);
        assertThat(call("POST", "/v1/responses").getStatus()).isEqualTo(200);
        assertThat(call("/api/llm-configs").getStatus()).isEqualTo(403);
        assertThat(NamespaceAccessInterceptor.isOpen("GET", "/api/voice")).as("a voice conversation in a session")
                .isTrue();
        assertThat(NamespaceAccessInterceptor.isOpen("GET", "/chat/voice")).isTrue();
        assertThat(call("/api/memoriesx").getStatus()).as("only the memory's own route").isEqualTo(403);
        assertThat(call("/api/sessionsx").getStatus()).as("only the sessions' own route").isEqualTo(403);
    }

    @Test
    void aUserReadsTheAgentsButOnlyAnAdminWritesThem() throws Exception {
        signedIn(ALICE);

        assertThat(call("GET", "/api/agents").getStatus()).isEqualTo(200);
        assertThat(call("GET", "/api/agents/a-1").getStatus()).isEqualTo(200);
        for (String[] request : List.of(new String[]{"POST", "/api/agents"}, new String[]{"PATCH", "/api/agents/a-1"},
                new String[]{"DELETE", "/api/agents/a-1"}, new String[]{"POST", "/api/agents/a-1/copy"})) {
            assertThat(call(request[0], request[1]).getStatus()).as(request[0] + " " + request[1]).isEqualTo(403);
        }

        signedIn(DAVID);
        assertThat(call("POST", "/api/agents").getStatus()).as("an admin writes them").isEqualTo(200);
    }

    @Test
    void theAdminsViewOfEverybodysMemoryIsAnAdminsAlone() throws Exception {
        signedIn(ALICE);

        assertThat(call("/admin/memories").getStatus()).isEqualTo(403);
        assertThat(call("/admin/memories").getStatus()).isEqualTo(403);
    }

    @Test
    void aPathNobodyThoughtAboutIsAnAdminsAndNotAUsers() throws Exception {
        signedIn(ALICE);

        for (String path : List.of("/some-screen-added-next-year", "/admin/a-screen-added-next-year")) {
            assertThat(call(path).getStatus()).as(path).isEqualTo(403);
        }
    }

    @Test
    void aRequestWithoutASignedInUserIsNotItsBusiness() throws Exception {
        assertThat(allowed("/admin/agents")).isTrue();
    }

    @Test
    void aRouteAnExtensionOpensToUsersLetsAMemberThroughAndNobodyElse() throws Exception {
        // What ExtensionService.opensToUsers answers for a manifest with
        // /admin/usage/** for admins and /admin/usage/mine/** for users.
        NamespaceAccessInterceptor withExtensions = new NamespaceAccessInterceptor(namespaces,
                ScopeSupplier.withHome(Scope.of(ACME, DAVID)),
                path -> path.equals("/admin/usage/mine") || path.startsWith("/admin/usage/mine/"));

        signedIn(ALICE);
        assertThat(status(withExtensions, "/admin/usage/mine")).isEqualTo(200);
        assertThat(status(withExtensions, "/admin/usage/mine/export")).isEqualTo(200);
        assertThat(status(withExtensions, "/admin/usage")).as("the admin's page of the same extension").isEqualTo(403);
        assertThat(status(interceptor, "/admin/usage/mine")).as("without extensions nothing is opened").isEqualTo(403);

        signedIn(UserId.of("mallory"));
        assertThat(status(withExtensions, "/admin/usage/mine"))
                .as("a route open to users is open to the namespace's users, not to anybody signed in")
                .isEqualTo(403);
    }

    private static int status(NamespaceAccessInterceptor interceptor, String path) throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();
        interceptor.preHandle(new MockHttpServletRequest("GET", path), response, new Object());
        return response.getStatus();
    }

    @Test
    void aPrefixOnlyMatchesWholeSegments() {
        assertThat(NamespaceAccessInterceptor.isOpen("GET", "/chat")).isTrue();
        assertThat(NamespaceAccessInterceptor.isOpen("GET", "/chat/session-1")).isTrue();
        assertThat(NamespaceAccessInterceptor.isOpen("GET", "/chatter"))
                .as("a screen that merely starts with an open name is not open").isFalse();
        assertThat(NamespaceAccessInterceptor.isOpen("GET", "/admin/namespaces-secret")).isFalse();
    }

    @Test
    void a_route_an_extension_s_manifest_opens_to_users_is_open_to_a_user() throws Exception {
        // Alice is a plain user of ACME (see the fixture); the predicate stands for the manifests' say.
        signedIn(ALICE);
        var withExtensions = new NamespaceAccessInterceptor(namespaces, ScopeSupplier.withHome(Scope.of(ACME, DAVID)),
                path -> path.startsWith("/admin/acme-crm/"));

        var response = new MockHttpServletResponse();
        assertThat(withExtensions.preHandle(new MockHttpServletRequest("GET", "/admin/acme-crm/dialogs/new"),
                response, new Object())).isTrue();
        var refused = new MockHttpServletResponse();
        assertThat(withExtensions.preHandle(new MockHttpServletRequest("GET", "/admin/other-ext/page"),
                refused, new Object())).isFalse();
        assertThat(refused.getStatus()).isEqualTo(403);
    }

    @Test
    void a_plain_member_reaches_the_live_stream_every_admin_page_opens() throws Exception {
        signedIn(ALICE);

        assertThat(call(UserStream.STREAM_URL).getStatus()).isEqualTo(200);
        assertThat(NamespaceAccessInterceptor.isOpen("GET", "/admin/streams"))
                .as("the list of all live streams stays an admin's")
                .isFalse();
    }
}
