package ai.mindconnect.agent.admin;

import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.admin.ui.rest.web.NamespaceAccessInterceptor;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.namespace.domain.NamespaceRole;
import ai.mindconnect.namespace.port.in.NamespaceService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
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

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * With authentication on, the chat page's voice WebSocket is a request of the UI like any other: its
 * handshake (a GET, so no CSRF token) passes on the login session and reaches the WebSocket handler,
 * from the page's own origin only, for a member of the namespace — an admin or not; no MVC interceptor
 * sees a handshake, the scope binding in front of it turns away who is no member. The API's endpoint stays
 * bearer-only: the same session gets nowhere there.
 *
 * <p>The handshake below lacks its key on purpose: the handler then answers 400 after the security
 * chain, the user check and the origin check have let it through, where a real upgrade would need a
 * real container.
 */
@SpringBootTest(properties = {
        "mindconnect.encryption.secret-key=test-key-32-characters-long-abcd",
        "mindconnect.auth.enabled=true",
        // A client registration that is never called: the session below is made by the test.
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
class VoiceBrowserHandshakeSecurityTest {

    @DynamicPropertySource
    static void tempDataDir(DynamicPropertyRegistry registry) {
        try {
            var dir = Files.createTempDirectory("mc-voice-security-test");
            registry.add("mindconnect.data.base-dir", dir::toString);
            registry.add("mindconnect.tools.base-dir", dir::toString);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Autowired MockMvc mvc;
    NamespaceService namespaces;

    @Autowired
    void askTheRuntime(LocalManagementRuntime runtime) {
        namespaces = runtime.namespaceService();
    }

    @Test
    void the_login_session_opens_the_browser_path() throws Exception {
        mvc.perform(handshake("/chat/voice", "http://localhost").session(signedIn()))
                .andExpect(status().isBadRequest());
    }

    @Test
    void without_a_session_the_browser_path_is_refused() throws Exception {
        mvc.perform(handshake("/chat/voice", "http://localhost"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void a_foreign_page_riding_the_session_is_refused() throws Exception {
        mvc.perform(handshake("/chat/voice", "https://evil.example").session(signedIn()))
                .andExpect(status().isForbidden());
    }

    @Test
    void the_api_endpoint_does_not_take_the_session() throws Exception {
        mvc.perform(handshake("/api/voice", "http://localhost").session(signedIn()))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void a_member_who_is_no_admin_talks_and_who_is_no_member_is_turned_away() throws Exception {
        Namespace acme = new Namespace("voice-acme");
        if (namespaces.findNamespace(acme).isEmpty()) {
            namespaces.create(acme.value(), "Acme", UserId.of("ann"));
            namespaces.invite(acme, UserId.of("ann"), namespaces.address("bob"), NamespaceRole.USER);
        }

        mvc.perform(handshake("/chat/voice", "http://localhost").header("X-Mindconnect-Namespace", acme.value())
                        .session(signedIn("bob")))
                .andExpect(status().isBadRequest());
        mvc.perform(handshake("/chat/voice", "http://localhost").header("X-Mindconnect-Namespace", acme.value())
                        .session(signedIn("carol")))
                .andExpect(status().isForbidden());
        assertThat(NamespaceAccessInterceptor.isOpen("GET", "/chat/voice")).isTrue();
        assertThat(NamespaceAccessInterceptor.isOpen("GET", "/api/voice")).isTrue();
    }

    /** A WebSocket handshake, all but its key. */
    private static MockHttpServletRequestBuilder handshake(String path, String origin) {
        return get(path)
                .header("Upgrade", "websocket")
                .header("Connection", "Upgrade")
                .header("Sec-WebSocket-Version", "13")
                .header("Origin", origin);
    }

    /** What the OIDC login leaves in the session. */
    private static MockHttpSession signedIn() {
        return signedIn("ann");
    }

    private static MockHttpSession signedIn(String name) {
        var idToken = OidcIdToken.withTokenValue("test").subject(name).claim("preferred_username", name)
                .issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(600)).build();
        var user = new DefaultOidcUser(List.of(new SimpleGrantedAuthority("ROLE_USER")), idToken);
        var session = new MockHttpSession();
        session.setAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY, new SecurityContextImpl(
                new OAuth2AuthenticationToken(user, user.getAuthorities(), "keycloak")));
        return session;
    }
}
