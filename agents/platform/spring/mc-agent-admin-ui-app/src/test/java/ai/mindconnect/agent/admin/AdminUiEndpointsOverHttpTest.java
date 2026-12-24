package ai.mindconnect.agent.admin;

import ai.mindconnect.agent.access.port.in.AccessGuard;
import ai.mindconnect.namespace.access.check.ReadCheckedLlmConfigService;
import ai.mindconnect.agent.scope.ThreadBoundScopeSupplier;
import ai.mindconnect.agent.admin.ui.session.SessionFileUiService;
import ai.mindconnect.agent.admin.ui.session.SessionUiService;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.agent.management.directory.SessionFileBrowser;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.common.DomainException;
import ai.mindconnect.agent.access.domain.AccessVote;
import ai.mindconnect.agent.access.port.out.AccessRule;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;
import ai.mindconnect.llm.management.port.in.LlmConfigService;
import ai.mindconnect.mcp.gateway.domain.McpServerId;
import ai.mindconnect.mcp.gateway.domain.McpServerRegistration;
import ai.mindconnect.mcp.gateway.domain.McpTarget;
import ai.mindconnect.mcp.gateway.port.in.McpRegistryAdmin;
import ai.mindconnect.plugin.Plugin;
import java.nio.file.Path;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import java.nio.charset.StandardCharsets;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockMultipartFile;
import ai.mindconnect.filestore.domain.StoredFile;
import ai.mindconnect.filestore.port.out.FileStore;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessDeniedException;
import ai.mindconnect.agent.access.domain.AccessPrincipal;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.namespace.domain.NamespaceRole;
import ai.mindconnect.namespace.port.in.NamespaceService;
import ai.mindconnect.ui.endpoint.UiEndpoints;
import ai.mindconnect.ui.endpoint.UiFilter;
import ai.mindconnect.ui.endpoint.UiRoute;
import ai.mindconnect.ui.endpoint.UiRouter;
import ai.mindconnect.agent.admin.ui.rest.web.NamespaceAccessInterceptor;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextImpl;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.core.oidc.user.DefaultOidcUser;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.forwardedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The screens that moved from Spring controllers to endpoints, through the real app with authentication on: a
 * screen comes back in the admin shell, a posted list arrives as a list, the servlet filters (security, CSRF,
 * onboarding, scope binding) and the {@code HandlerInterceptor}s of the
 * {@code WebMvcConfigurer}s still run in front of them, an upload is stored, the downloads keep the headers the
 * controllers gave them, and refusals answer as the controllers' did — 503 and 413 with their reason.
 */
@SpringBootTest(properties = {
        // The admin's own frame and sign-in, which the app shell replaces where it is on.
        "shell.enabled=false",
        "mindconnect.encryption.secret-key=test-key-32-characters-long-abcd",
        "mindconnect.auth.enabled=true",
        // A client registration that is never called: the sessions below are made by the test.
        "spring.security.oauth2.client.registration.keycloak.client-id=mc-test",
        "spring.security.oauth2.client.registration.keycloak.client-secret=unused",
        "spring.security.oauth2.client.registration.keycloak.authorization-grant-type=authorization_code",
        "spring.security.oauth2.client.registration.keycloak.redirect-uri={baseUrl}/login/oauth2/code/{registrationId}",
        "spring.security.oauth2.client.registration.keycloak.scope=openid",
        "spring.security.oauth2.client.provider.keycloak.authorization-uri=http://127.0.0.1:9/auth",
        "spring.security.oauth2.client.provider.keycloak.token-uri=http://127.0.0.1:9/token",
        "spring.security.oauth2.client.provider.keycloak.jwk-set-uri=http://127.0.0.1:9/certs",
        "mindconnect.auth.jwt.issuer-uri=http://127.0.0.1:9/realms/test"
})
@AutoConfigureMockMvc
@Import(AdminUiEndpointsOverHttpTest.Probe.class)
class AdminUiEndpointsOverHttpTest {

    private static final Namespace ACME = new Namespace("acme");
    private static final String REFUSING = "/admin/test/refusing";
    private static final String UNAVAILABLE = "/admin/test/unavailable";
    private static final String CSRF = "test-csrf-token";
    private static final String CONTROLLER_SCREEN = "/admin/test/controller-screen";
    private static final String BROWSER = "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8";
    /** The routes a member who is no admin may reach; every other route is the namespace admin's. */
    private static final List<String> OPEN_TO_NAMESPACE_MEMBERS = List.of(
            "GET /admin/stream",
            "GET /admin/namespaces", "POST /admin/namespaces/switch/{id}", "GET /admin/namespaces/new",
            "POST /admin/namespaces", "POST /admin/namespaces/personal", "GET /admin/namespaces/{id}/environment/new",
            "POST /admin/namespaces/{id}/environment", "DELETE /admin/namespaces/{id}/environment/{name}",
            "POST /admin/namespaces/{id}/members", "DELETE /admin/namespaces/{id}/members/{member}",
            "POST /admin/namespaces/{id}/members/{member}/promote",
            "POST /admin/namespaces/{id}/members/{member}/demote", "POST /admin/namespaces/{id}/leave",
            "DELETE /admin/namespaces/{id}", "GET /admin/namespaces/{id}/groups/new",
            "GET /admin/namespaces/{id}/groups/{group}/edit", "POST /admin/namespaces/{id}/groups",
            "DELETE /admin/namespaces/{id}/groups/{group}",
            "GET /no-access", "POST /no-access/personal",
            "GET /admin/profile/tokens/new", "POST /admin/profile/tokens", "DELETE /admin/profile/tokens/{id}",
            "GET /admin/profile", "POST /admin/profile/time-zone", "GET /admin/profile/environment/new",
            "POST /admin/profile/environment", "DELETE /admin/profile/environment/{name}",
            "GET /admin/profile/namespaces/{id}/invite", "POST /admin/profile/namespaces/{id}/members",
            "POST /admin/profile/namespaces/{id}/leave", "DELETE /admin/profile/namespaces/{id}",
            "GET /admin/profile/memory/{row}", "DELETE /admin/profile/memory/{row}",
            "GET /admin/connections/{provider}/new", "GET /admin/connections/{id}/edit",
            "GET /admin/connections/{id}/reconnect", "POST /admin/connections/add/{provider}",
            "POST /admin/connections/{id}", "POST /admin/connections/{id}/test",
            "POST /admin/connections/{id}/default", "DELETE /admin/connections/{id}",
            "GET /admin/user-tools/new", "POST /admin/user-tools/new", "POST /admin/user-tools/add-many",
            "POST /admin/user-tools/add/{toolName}", "GET /admin/user-tools/{id}/edit", "POST /admin/user-tools/{id}",
            "POST /admin/user-tools/{id}/toggle", "DELETE /admin/user-tools/{id}",
            "GET /admin/sessions/{sessionId}/memory", "POST /admin/sessions/{sessionId}/memory/compress",
            "GET /admin/sessions/{sessionId}/todos", "DELETE /admin/sessions/{sessionId}/todos",
            "GET /admin/sessions/{sessionId}/files", "GET /admin/sessions/{sessionId}/files/folder",
            "GET /admin/sessions/{sessionId}/files/content", "GET /admin/sessions/{sessionId}/files/view",
            "POST /admin/sessions/{sessionId}/files/save", "POST /admin/sessions/{sessionId}/files/delete",
            "GET /admin/sessions/{sessionId}/files/zip", "GET /admin/sessions/{sessionId}/traces",
            "GET /admin/sessions/{sessionId}/traces/table", "POST /admin/sessions/{sessionId}/traces/search",
            "GET /admin/sessions/{sessionId}/traces/{traceId}", "GET /admin/sessions/{sessionId}/usage",
            "GET /admin/about",
            "GET /",
            "GET /login",
            "GET /admin/notifications", "POST /admin/notifications/{id}/dismiss",
            "POST /admin/notifications/dismiss-all",
            "GET /admin/tasks", "POST /admin/tasks/{taskId}/cancel",
            "POST /chat/sessions/{sessionId}/voice/transcribe", "GET /chat/sessions/{sessionId}/attach-dialog",
            "POST /chat/sessions/{sessionId}/chat-files", "DELETE /chat/sessions/{sessionId}/chat-files",
            "GET /chat/sessions/{sessionId}/chat-files/{fileId}/content",
            "GET /chat/sessions/{sessionId}/tool-results/{messageId}", "GET /chat", "POST /chat/sessions",
            "GET /chat/sessions/{sessionId}", "POST /chat/agents/{agentId}/sessions",
            "GET /chat/sessions/{sessionId}/rename", "POST /chat/sessions/{sessionId}/rename",
            "GET /chat/sessions/{sessionId}/section", "POST /chat/sessions/{sessionId}/section",
            "GET /chat/sections/{sectionId}/rename", "POST /chat/sections/{sectionId}/rename",
            "POST /chat/sessions/{sessionId}/delete", "POST /chat/sessions/{sessionId}/fork-on-current-agent",
            "POST /chat/sessions/{sessionId}/fork-as-child", "GET /chat/sessions/{sessionId}/settings",
            "POST /chat/sessions/{sessionId}/settings/agent", "POST /chat/sessions/{sessionId}/settings",
            "GET /chat/streams", "DELETE /chat/streams/{channelId}", "GET /chat/streams/{channelId}/sse",
            "GET /chat/sessions/{sessionId}/tools-dialog", "POST /chat/sessions/{sessionId}/tools",
            "POST /chat/sessions/{sessionId}/tools/group", "GET /chat/sessions/{sessionId}/subagents-dialog",
            "POST /chat/sessions/{sessionId}/subagents", "GET /chat/sessions/{sessionId}/subagents/test-dialog",
            "POST /chat/sessions/{sessionId}/subagents/test", "GET /chat/tool-connections/check",
            "DELETE /chat/sessions/{sessionId}/chat", "POST /chat/sessions/{sessionId}/steer",
            "POST /chat/sessions/{sessionId}/queue", "DELETE /chat/sessions/{sessionId}/waiting-messages/{messageId}",
            "POST /chat/sessions/{sessionId}/messages", "POST /chat/sessions/{sessionId}/interruptions/answer",
            "POST /chat/sessions/{sessionId}/messages/{seq}/regenerate", "DELETE /chat/sessions/{sessionId}/messages",
            "GET /chat/sessions/{sessionId}/directories-dialog", "GET /chat/sessions/{sessionId}/directories",
            "POST /chat/sessions/{sessionId}/directories/go", "POST /chat/sessions/{sessionId}/directories/use",
            "POST /chat/sessions/{sessionId}/directories/create", "POST /chat/sessions/{sessionId}/directories/add",
            "POST /chat/sessions/{sessionId}/directories/remove");
    private static final AtomicReference<Path> DATA = new AtomicReference<>();

    @DynamicPropertySource
    static void tempDataDir(DynamicPropertyRegistry registry) {
        try {
            var dir = Files.createTempDirectory("mc-endpoints-http-test");
            registry.add("mindconnect.data.base-dir", dir::toString);
            registry.add("mindconnect.tools.base-dir", dir::toString);
            registry.add("mindconnect.tools.working-dir-root", dir::toString);
            DATA.set(dir);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * What the test adds to the router: a look at the scope a handler runs in, a route the policy refuses and one
     * that refuses as a screen without trace persistence does.
     */
    @TestConfiguration
    static class Probe {

        static final AtomicReference<Namespace> SCOPE_SEEN = new AtomicReference<>();
        static final AtomicBoolean HIDING = new AtomicBoolean();
        static final String HIDDEN = "hidden";

        /** While hiding: no LLM config or MCP server named {@value #HIDDEN} to read, no agent of that name to manage or use. */
        @Bean
        Plugin hidingRule() {
            return Plugin.of("test-hiding", registry -> registry.contribute(AccessRule.class, (who, action, what) -> {
                boolean unreadable = action == AccessAction.READ
                        && (what instanceof AccessResource.LlmConfig llm && llm.name().equals(HIDDEN)
                        || what instanceof AccessResource.McpServer server && server.name().equals(HIDDEN));
                boolean unmanageable = (action == AccessAction.MANAGE || action == AccessAction.USE)
                        && what instanceof AccessResource.Agent agent && agent.name().equals(HIDDEN);
                return HIDING.get() && (unreadable || unmanageable) ? AccessVote.DENY : AccessVote.ABSTAIN;
            }));
        }

        @Bean
        UiFilter scopeProbe(ScopeSupplier scope) {
            return (request, next) -> {
                SCOPE_SEEN.set(scope.namespace());
                return next.handle(request);
            };
        }

        /** A screen an annotated controller still serves, as an extension's are; found by the component scan. */
        @org.springframework.web.bind.annotation.RestController
        static class ControllerScreen {
            @org.springframework.web.bind.annotation.GetMapping(CONTROLLER_SCREEN)
            ai.mindconnect.ui.model.UiPage screen() {
                return ai.mindconnect.ui.model.UiPage.of(CONTROLLER_SCREEN, ai.mindconnect.ui.model.UiText.of("jobs"));
            }
        }

        @Bean
        UiEndpoints unavailable() {
            return router -> router.handle(UiRoute.get(UNAVAILABLE), request -> {
                throw new DomainException(SessionUiService.UNAVAILABLE, "LLM call trace persistence is not enabled");
            });
        }

        @Bean
        UiEndpoints refusing() {
            return router -> router.handle(UiRoute.get(REFUSING), request -> {
                throw new AccessDeniedException(AccessPrincipal.of(Scope.of(ACME, UserId.of("ann"))), AccessAction.USE,
                        AccessResource.Agent.of("secret"));
            });
        }
    }

    @Autowired MockMvc mvc;
    @Autowired UiRouter router;
    NamespaceService namespaces;
    FileStore fileStore;
    @Autowired ScopeSupplier scope;
    AgentManagement agents;
    LlmConfigService llmConfigs;
    @Autowired McpRegistryAdmin mcpServers;
    @Autowired LocalManagementRuntime runtime;

    @Autowired
    void askTheRuntime(LocalManagementRuntime runtime) {
        namespaces = runtime.namespaceService();
        fileStore = runtime.get(FileStore.class);
        agents = runtime.agentManagement();
        llmConfigs = new ReadCheckedLlmConfigService(runtime.get(LlmConfigService.class),
                () -> runtime.find(AccessGuard.class));
    }

    @BeforeEach
    void namespace() {
        if (namespaces.findNamespace(ACME).isEmpty()) {
            namespaces.create(ACME.value(), "Acme", UserId.of("ann"));
            namespaces.invite(ACME, UserId.of("ann"), namespaces.address("bob"), NamespaceRole.USER);
        }
    }

    @Test
    void aScreenComesBackInTheAdminShell_inTheBoundNamespace_withTheInterceptorsRun() throws Exception {
        MockHttpSession session = signedIn("ann");

        mvc.perform(inAcme(get("/admin/agents")).session(session).accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.type").value("page"))
                .andExpect(jsonPath("$.node.id").value("admin-layout"))
                .andExpect(jsonPath("$.node.header.user.name").value("ann"));

        assertThat(Probe.SCOPE_SEEN.get()).as("ScopeBindingFilter bound the namespace the request named")
                .isEqualTo(ACME);
        assertThat(session.getAttribute("mindconnect.setup.checked")).as("UserSetupInterceptor ran")
                .isEqualTo(Boolean.TRUE);
        assertThat(session.getAttribute("mindconnect.namespace.onboarded")).as("NamespaceOnboardingFilter ran")
                .isEqualTo(Boolean.TRUE);
    }

    @Test
    void theMemoriesScreenComesBackInTheAdminShell_withTheMenu() throws Exception {
        mvc.perform(inAcme(get("/admin/memories")).session(signedIn("ann")).accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.type").value("page"))
                .andExpect(jsonPath("$.node.id").value("admin-layout"))
                .andExpect(jsonPath("$.node.menu").exists());
    }

    @Test
    void aScreenIsAnsweredAtItsOwnAddress_withoutAForward() throws Exception {
        mvc.perform(inAcme(get("/admin/agents")).session(signedIn("ann")).accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(forwardedUrl(null))
                .andExpect(jsonPath("$.type").value("page"));
        mvc.perform(inAcme(get("/admin/api/agents")).session(signedIn("ann")).accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isNotFound());
    }

    @Test
    void aMemberWhoIsNoAdminIsStoppedBeforeTheShellToo() throws Exception {
        mvc.perform(inAcme(get("/admin/agents")).session(signedIn("bob")).header(HttpHeaders.ACCEPT, BROWSER))
                .andExpect(status().isForbidden());
        mvc.perform(inAcme(get("/admin/profile")).session(signedIn("bob")).header(HttpHeaders.ACCEPT, BROWSER))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("/js/app.js")));
    }

    @Test
    void everyRouteIsForAdminsOnly_butTheListedOnesThatAreOpenToTheNamespacesMembers() {
        List<String> open = router.routes().stream()
                .filter(route -> NamespaceAccessInterceptor.isOpen(route.method(), route.path()))
                .map(route -> route.method() + " " + route.path()).toList();

        assertThat(router.routes()).as("the router holds the screens").hasSizeGreaterThan(100);
        assertThat(open).containsExactlyInAnyOrderElementsOf(OPEN_TO_NAMESPACE_MEMBERS);
    }

    @Test
    void aBrowserLoadingAScreenGetsTheBrandedShell_theAppGetsThePage() throws Exception {
        MockHttpSession session = signedIn("ann");
        for (String screen : List.of("/admin/agents", "/chat", "/mcp-gateway", CONTROLLER_SCREEN)) {
            mvc.perform(inAcme(get(screen)).session(session).header(HttpHeaders.ACCEPT, BROWSER))
                    .andExpect(status().isOk())
                    .andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_HTML))
                    .andExpect(content().string(containsString("/js/app.js")))
                    .andExpect(content().string(containsString("<title>")));
        }
        mvc.perform(inAcme(get(CONTROLLER_SCREEN)).session(session).accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.type").value("page"));
    }

    @Test
    void theEntryAddressesAnswerSignedOut() throws Exception {
        mvc.perform(get("/").header(HttpHeaders.ACCEPT, BROWSER))
                .andExpect(status().isSeeOther())
                .andExpect(header().string(HttpHeaders.LOCATION, "/chat"));
        mvc.perform(get("/login").header(HttpHeaders.ACCEPT, BROWSER))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_HTML))
                .andExpect(content().string(containsString("<title>Sign in \u2014 ")))
                .andExpect(content().string(containsString("id=\"brand-title\"")));
        mvc.perform(get("/admin/agents").header(HttpHeaders.ACCEPT, BROWSER))
                .andExpect(status().isFound())
                .andExpect(header().string(HttpHeaders.LOCATION, containsString("/login")));
        mvc.perform(get("/auth/callback").header(HttpHeaders.ACCEPT, "text/html"))
                .andExpect(status().isFound())
                .andExpect(header().string(HttpHeaders.LOCATION, containsString("/login")));
    }

    @Test
    void theShellAndTheSignInPageHaveNoFileAddresses() throws Exception {
        MockHttpSession session = signedIn("ann");
        for (String file : List.of("/index.html", "/login.html", "/no-access.html")) {
            mvc.perform(get(file).session(session).header(HttpHeaders.ACCEPT, BROWSER))
                    .andExpect(status().isNotFound());
        }
    }

    @Test
    void theNoAccessPageIsA403InTheBrandingWithTheReloginNote() throws Exception {
        mvc.perform(get("/no-access").session(signedIn("bob")).header(HttpHeaders.ACCEPT, BROWSER))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_HTML))
                .andExpect(content().string(containsString("Sorry \u2014 you are not registered here.")))
                .andExpect(content().string(containsString("<title>No access \u2014 ")))
                .andExpect(header().stringValues(HttpHeaders.SET_COOKIE, org.hamcrest.Matchers.hasItem(
                        org.hamcrest.Matchers.allOf(org.hamcrest.Matchers.startsWith("mc-relogin=1; Path=/; Max-Age=600;"),
                                containsString("HttpOnly"), containsString("SameSite=Lax")))));
        mvc.perform(get("/no-access").header(HttpHeaders.ACCEPT, BROWSER))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void creatingAPersonalNamespaceNeedsASignInAndTheCsrfToken() throws Exception {
        mvc.perform(post("/no-access/personal").session(signedIn("bob")))
                .andExpect(status().isForbidden());
        mvc.perform(withCsrf(post("/no-access/personal")))
                .andExpect(status().isUnauthorized());
        mvc.perform(withCsrf(post("/no-access/personal")).session(signedIn("bob")))
                .andExpect(status().isSeeOther())
                .andExpect(header().string(HttpHeaders.LOCATION, "/"));
    }

    @Test
    void aPostedListArrivesAsAList() throws Exception {
        mvc.perform(withCsrf(inAcme(post("/admin/access/field"))).session(signedIn("ann"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"access\":\"SELECTED\",\"accessWho\":[\"user:bob@local\",\"group:support\"]}"))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.patches[0].targetId").value("accessWho"))
                .andExpect(jsonPath("$.patches[0].node.value").value(
                        org.hamcrest.Matchers.contains("user:bob@local", "group:support")));
    }

    @Test
    void aPostWithoutTheCsrfTokenIsRefused() throws Exception {
        mvc.perform(inAcme(post("/admin/access/field")).session(signedIn("ann"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"access\":\"SELECTED\"}"))
                .andExpect(status().isForbidden());
    }

    /** Signed out, a moved screen asks for a sign-in as a screen still on a controller does. */
    @Test
    void signedOutIsRefusedAsBefore() throws Exception {
        mvc.perform(get("/admin/agents").accept(MediaType.APPLICATION_JSON)).andExpect(status().isUnauthorized());
        mvc.perform(get("/admin/skills").accept(MediaType.APPLICATION_JSON)).andExpect(status().isUnauthorized());
    }

    @Test
    void aUserOfTheNamespaceIsStoppedByTheNamespaceAccessInterceptor() throws Exception {
        mvc.perform(inAcme(get("/admin/agents")).session(signedIn("bob")).accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isForbidden())
                .andExpect(result -> assertThat(result.getResponse().getErrorMessage())
                        .isEqualTo("Only an admin of 'acme' may do that"));
    }

    /** The NamespaceAccessInterceptor runs on the router's routes: a member who is no admin chats, but administers nothing. */
    @Test
    void aMemberWhoIsNoAdminChatsButIsStoppedOnTheAdminRoutes_readingAndWriting() throws Exception {
        MockHttpSession bob = signedIn("bob");
        String refusal = "Only an admin of 'acme' may do that";

        mvc.perform(inAcme(get("/admin/agents")).session(bob).accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isForbidden())
                .andExpect(result -> assertThat(result.getResponse().getErrorMessage()).isEqualTo(refusal));
        mvc.perform(inAcme(get("/admin/agents")).session(bob).header(HttpHeaders.ACCEPT, BROWSER))
                .andExpect(status().isForbidden())
                .andExpect(result -> assertThat(result.getResponse().getErrorMessage()).isEqualTo(refusal));
        mvc.perform(withCsrf(inAcme(post("/admin/agents"))).session(bob)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"bobs\"}"))
                .andExpect(status().isForbidden())
                .andExpect(result -> assertThat(result.getResponse().getErrorMessage()).isEqualTo(refusal));
        mvc.perform(inAcme(get("/chat")).session(bob).accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.type").value("page"));
        mvc.perform(inAcme(get("/chat")).session(bob).header(HttpHeaders.ACCEPT, BROWSER))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("/js/app.js")));
    }

    @Test
    void refusalsAnswerAsTheControllersDid() throws Exception {
        mvc.perform(inAcme(get("/admin/agents/nobody/edit")).session(signedIn("ann")))
                .andExpect(status().isNotFound())
                .andExpect(content().string(""));
        mvc.perform(withCsrf(inAcme(post("/admin/agents"))).session(signedIn("ann"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\" \"}"))
                .andExpect(status().isBadRequest())
                .andExpect(content().string(""));
        // The global AccessDeniedAdvice applies to the router's handlers as it does to controllers.
        mvc.perform(inAcme(get(REFUSING)).session(signedIn("ann")))
                .andExpect(status().isForbidden())
                .andExpect(content().string(containsString("secret")));
    }

    /**
     * As next's controllers answered, on the admin's routes and the chat's: what one may see but not change or
     * use is 403, what one may not read is 404.
     */
    @Test
    void refusalsOfTheAccessPolicyAnswerAsTheControllersDid() throws Exception {
        Scope ann = Scope.of(ACME, UserId.of("ann"));
        ThreadBoundScopeSupplier bound = (ThreadBoundScopeSupplier) scope;
        ManagedAgent agent = bound.runIn(ann, () -> agents.getAgents().stream()
                .filter(each -> each.definition().name().equals(Probe.HIDDEN)).findFirst()
                .orElseGet(() -> agents.create(ManagedAgent.of(AgentDefinition.of(Probe.HIDDEN, "any")))));
        LlmConfig config = bound.runIn(ann, () -> llmConfigs.findConfig(Probe.HIDDEN).orElseGet(() -> llmConfigs.save(
                LlmConfig.of(Probe.HIDDEN, StandardLlmModelProvider.ANTHROPIC, "claude-opus-5").withApiKey("key"))));
        bound.runIn(ann, () -> mcpServers.save(new McpServerRegistration(
                McpServerId.of(Probe.HIDDEN), Probe.HIDDEN, null, true, Probe.HIDDEN,
                new McpTarget.Http(java.net.URI.create("http://localhost:1/mcp"), Map.of()), null)));
        MockHttpSession session = signedIn("ann");
        Probe.HIDING.set(true);
        try {
            mvc.perform(withCsrf(inAcme(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                            .put("/admin/agents/" + agent.id().value()))).session(session)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"name\":\"hidden\",\"description\":\"mine now\"}"))
                    .andExpect(status().isForbidden())
                    .andExpect(content().string(containsString("hidden")));
            mvc.perform(withCsrf(inAcme(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                            .put("/admin/llm-configs/" + config.id().value()))).session(session)
                            .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"hidden\"}"))
                    .andExpect(status().isNotFound());
            mvc.perform(withCsrf(inAcme(post("/mcp-gateway/api/hidden/save"))).session(session)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"displayName\":\"mine\",\"toolNamePrefix\":\"hidden\","
                                    + "\"target\":\"{\\\"type\\\":\\\"http\\\",\\\"url\\\":\\\"http://localhost:2/mcp\\\"}\"}"))
                    .andExpect(status().isNotFound());
            mvc.perform(withCsrf(inAcme(post("/chat/agents/" + agent.id().value() + "/sessions"))).session(session))
                    .andExpect(status().isForbidden())
                    .andExpect(content().string(containsString("hidden")));
        } finally {
            Probe.HIDING.set(false);
        }
        assertThat(bound.runIn(ann, () -> agents.getAgents().stream()
                .filter(each -> each.id().equals(agent.id())).findFirst().orElseThrow().definition().description()))
                .isNotEqualTo("mine now");
        assertThat(bound.runIn(ann, () -> mcpServers.findById(McpServerId.of(Probe.HIDDEN))))
                .get().extracting(McpServerRegistration::displayName).isEqualTo(Probe.HIDDEN);
    }

    @Test
    void anUploadIsStored_andItsDownloadKeepsItsHeaders() throws Exception {
        MockHttpSession session = signedIn("ann");
        var upload = new MockMultipartFile("vs-files-upload", "notes.txt", "text/plain",
                "hello".getBytes(StandardCharsets.UTF_8));

        mvc.perform(withCsrf(inAcme(multipart("/admin/vector-stores/files/upload").file(upload))).session(session)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.node.id").value("admin-layout"));

        StoredFile stored = ((ThreadBoundScopeSupplier) scope).runIn(Scope.of(ACME, UserId.of("ann")),
                () -> fileStore.list()).stream().filter(f -> f.name().equals("notes.txt")).findFirst().orElseThrow();
        assertThat(stored.createdBy("ann")).isTrue();
        mvc.perform(inAcme(get("/admin/vector-stores/files/" + stored.id().value() + "/content")).session(session))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, "text/plain"))
                .andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION,
                        "attachment; filename=\"=?UTF-8?Q?notes.txt?=\"; filename*=UTF-8''notes.txt"))
                .andExpect(header().stringValues("X-Content-Type-Options", "nosniff"))
                .andExpect(header().doesNotExist(HttpHeaders.CONTENT_LENGTH))
                .andExpect(content().string("hello"));
    }

    @Test
    void whatCannotBeShownNowIs503WithTheReason() throws Exception {
        mvc.perform(inAcme(get(UNAVAILABLE)).session(signedIn("ann"))
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isServiceUnavailable())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, "text/plain;charset=UTF-8"))
                .andExpect(content().string("LLM call trace persistence is not enabled"));
    }

    /** A file of the session is viewed inline, with its length, and a folder too large to zip is refused unzipped. */
    @Test
    void aSessionFileIsViewedInline_andAFolderTooLargeIsRefusedWithTheReason() throws Exception {
        Path work = Files.createDirectories(DATA.get().resolve("endpoints-work"));
        Files.writeString(work.resolve("notes.txt"), "hello ä");
        Path big = Files.createDirectories(work.resolve("big"));
        for (int i = 0; i <= SessionFileBrowser.MAX_ARCHIVE_FILES; i++) Files.writeString(big.resolve("f" + i), "x");
        ManagedAgent agent = ((ThreadBoundScopeSupplier) scope).runIn(Scope.of(ACME, UserId.of("ann")),
                () -> agents.getAgents().stream().findFirst().orElseThrow());
        ManagedSession opened = runtime.in(Scope.of(ACME, UserId.of("ann"))).sessionManagement()
                .createSession(agent.sessionSpec(UserId.of("ann")).inDirectory(work));
        String files = "/admin/sessions/" + opened.id().value() + "/files";
        String root = work.toRealPath().toString();
        MockHttpSession session = signedIn("ann");

        mvc.perform(inAcme(get(files + "/content")).param("root", root).param("path", "notes.txt").session(session))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, "text/plain;charset=UTF-8"))
                .andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION,
                        "inline; filename=\"=?UTF-8?Q?notes.txt?=\"; filename*=UTF-8''notes.txt"))
                .andExpect(header().string(HttpHeaders.CONTENT_LENGTH, "8"))
                .andExpect(header().stringValues("X-Content-Type-Options", "nosniff"))
                .andExpect(content().bytes("hello ä".getBytes(StandardCharsets.UTF_8)));
        mvc.perform(inAcme(get(files + "/zip")).param("root", root).param("path", "big").session(session))
                .andExpect(status().isPayloadTooLarge())
                .andExpect(header().doesNotExist(HttpHeaders.CONTENT_DISPOSITION))
                .andExpect(content().string(SessionFileUiService.ZIP_TOO_LARGE));
    }

    @Test
    void theIconCatalogIsJsonCachedForADay() throws Exception {
        mvc.perform(inAcme(get("/admin/icons")).session(signedIn("ann")).accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "private, max-age=86400"))
                .andExpect(jsonPath("$").isArray());
    }

    /** An id nobody registered is not found on the screens served at their own address, instead of their list in its place. */
    @Test
    void anUnknownIdOfTheGatewayAndTheRegistryIsNotFound() throws Exception {
        MockHttpSession session = signedIn("ann");
        for (String address : List.of("/mcp-gateway/api", "/mcp-gateway/nobody", "/registry/api",
                "/registry/nobody/edit", "/registry/nobody/entry/x")) {
            mvc.perform(inAcme(get(address)).session(session).accept(MediaType.APPLICATION_JSON))
                    .andExpect(status().isNotFound());
        }
        mvc.perform(inAcme(get("/mcp-gateway/")).session(session).accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.node.id").value("admin-layout"));
    }

    private static MockHttpServletRequestBuilder inAcme(MockHttpServletRequestBuilder request) {
        return request.header("X-Mindconnect-Namespace", ACME.value());
    }

    /** The double-submit cookie the SPA sends back as a header. */
    private static MockHttpServletRequestBuilder withCsrf(MockHttpServletRequestBuilder request) {
        return request.cookie(new Cookie("XSRF-TOKEN", CSRF)).header("X-XSRF-TOKEN", CSRF);
    }

    /** What the OIDC login leaves in the session. */
    private static MockHttpSession signedIn(String user) {
        var idToken = OidcIdToken.withTokenValue("test").subject(user).claim("preferred_username", user)
                .issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(600)).build();
        var principal = new DefaultOidcUser(List.of(new SimpleGrantedAuthority("ROLE_USER")), idToken);
        var session = new MockHttpSession();
        session.setAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY, new SecurityContextImpl(
                new OAuth2AuthenticationToken(principal, principal.getAuthorities(), "keycloak")));
        return session;
    }
}
