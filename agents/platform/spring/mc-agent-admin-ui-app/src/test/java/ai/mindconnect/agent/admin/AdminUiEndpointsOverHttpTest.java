package ai.mindconnect.agent.admin;

import ai.mindconnect.agent.scope.ThreadBoundScopeSupplier;
import ai.mindconnect.agent.admin.ui.session.SessionFileUiService;
import ai.mindconnect.agent.admin.ui.session.SessionTraceUiService;
import ai.mindconnect.agent.admin.ui.session.SessionUiService;
import ai.mindconnect.agent.api.service.ChatOpening;
import ai.mindconnect.agent.management.directory.SessionFileBrowser;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.common.DomainException;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import java.nio.file.Path;
import static org.mockito.Mockito.when;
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
 * onboarding, scope binding, same-URL forwarding) and the {@code HandlerInterceptor}s of the
 * {@code WebMvcConfigurer}s still run in front of them, an upload is stored, the downloads keep the headers the
 * controllers gave them, and refusals answer as the controllers' did — 503 and 413 with their reason.
 */
@SpringBootTest(properties = {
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
    private static final String REFUSING = "/admin/api/test/refusing";
    private static final String CSRF = "test-csrf-token";
    private static final String CONTROLLER_SCREEN = "/admin/test/controller-screen";
    private static final String BROWSER = "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8";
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

    /** What the test adds to the router: a look at the scope a handler runs in, and a route the policy refuses. */
    @TestConfiguration
    static class Probe {

        static final AtomicReference<Namespace> SCOPE_SEEN = new AtomicReference<>();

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
        UiEndpoints refusing() {
            return router -> router.handle(UiRoute.get(REFUSING), request -> {
                throw new AccessDeniedException(AccessPrincipal.of(Scope.of(ACME, UserId.of("ann"))), AccessAction.USE,
                        AccessResource.Agent.of("secret"));
            });
        }
    }

    @Autowired MockMvc mvc;
    @Autowired NamespaceService namespaces;
    @Autowired FileStore fileStore;
    @Autowired ScopeSupplier scope;
    @Autowired AgentManagement agents;
    @Autowired ChatOpening chats;
    /** Stands in for the trace service, so that it refuses as one without trace persistence does. */
    @MockitoBean SessionTraceUiService traces;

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

        mvc.perform(inAcme(get("/admin/api/agents")).session(session).accept(MediaType.APPLICATION_JSON))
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
    void theSameUrlFilterStillForwardsTheScreensAddress() throws Exception {
        mvc.perform(inAcme(get("/admin/agents")).session(signedIn("ann")).accept(MediaType.APPLICATION_JSON))
                .andExpect(forwardedUrl("/admin/api/agents"));
    }

    @Test
    void aBrowserLoadingAScreenGetsTheBrandedShell_theAppGetsThePage() throws Exception {
        MockHttpSession session = signedIn("ann");
        for (String screen : List.of("/admin/api/agents", "/chat/api", "/mcp-gateway", CONTROLLER_SCREEN)) {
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
        for (String login : List.of("/login", "/login.html")) {
            mvc.perform(get(login).header(HttpHeaders.ACCEPT, BROWSER))
                    .andExpect(status().isOk())
                    .andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_HTML))
                    .andExpect(content().string(containsString("<title>Sign in \u2014 ")))
                    .andExpect(content().string(containsString("id=\"brand-title\"")));
        }
        mvc.perform(get("/admin/agents").header(HttpHeaders.ACCEPT, BROWSER))
                .andExpect(status().isFound())
                .andExpect(header().string(HttpHeaders.LOCATION, containsString("/login")));
        mvc.perform(get("/auth/callback").header(HttpHeaders.ACCEPT, "text/html"))
                .andExpect(status().isFound())
                .andExpect(header().string(HttpHeaders.LOCATION, containsString("/login")));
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
        mvc.perform(withCsrf(inAcme(post("/admin/api/access/field"))).session(signedIn("ann"))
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
        mvc.perform(inAcme(post("/admin/api/access/field")).session(signedIn("ann"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"access\":\"SELECTED\"}"))
                .andExpect(status().isForbidden());
    }

    /** Signed out, a moved screen asks for a sign-in as a screen still on a controller does. */
    @Test
    void signedOutIsRefusedAsBefore() throws Exception {
        mvc.perform(get("/admin/api/agents").accept(MediaType.APPLICATION_JSON)).andExpect(status().isUnauthorized());
        mvc.perform(get("/admin/api/skills").accept(MediaType.APPLICATION_JSON)).andExpect(status().isUnauthorized());
    }

    @Test
    void aUserOfTheNamespaceIsStoppedByTheNamespaceAccessInterceptor() throws Exception {
        mvc.perform(inAcme(get("/admin/api/agents")).session(signedIn("bob")).accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isForbidden())
                .andExpect(result -> assertThat(result.getResponse().getErrorMessage())
                        .isEqualTo("Only an admin of 'acme' may do that"));
    }

    @Test
    void refusalsAnswerAsTheControllersDid() throws Exception {
        mvc.perform(inAcme(get("/admin/api/agents/nobody/edit")).session(signedIn("ann")))
                .andExpect(status().isNotFound())
                .andExpect(content().string(""));
        mvc.perform(withCsrf(inAcme(post("/admin/api/agents"))).session(signedIn("ann"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\" \"}"))
                .andExpect(status().isBadRequest())
                .andExpect(content().string(""));
        // The global AccessDeniedAdvice applies to the router's handlers as it does to controllers.
        mvc.perform(inAcme(get(REFUSING)).session(signedIn("ann")))
                .andExpect(status().isForbidden())
                .andExpect(content().string(containsString("secret")));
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
        when(traces.traces("s1", false)).thenThrow(
                new DomainException(SessionUiService.UNAVAILABLE, "LLM call trace persistence is not enabled"));

        mvc.perform(inAcme(get("/admin/api/sessions/s1/traces")).session(signedIn("ann"))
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
        ManagedSession opened = ((ThreadBoundScopeSupplier) scope).runIn(Scope.of(ACME, UserId.of("ann")),
                () -> chats.open(agents.getAgents().stream().findFirst().orElseThrow().id(), UserId.of("ann"), null,
                        work.toString(), List.of()));
        String files = "/admin/api/sessions/" + opened.id().value() + "/files";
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
        mvc.perform(inAcme(get("/admin/api/icons")).session(signedIn("ann")).accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "private, max-age=86400"))
                .andExpect(jsonPath("$").isArray());
    }

    /** An id nobody registered is not found on the same-URL screens, instead of their list in its place. */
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
