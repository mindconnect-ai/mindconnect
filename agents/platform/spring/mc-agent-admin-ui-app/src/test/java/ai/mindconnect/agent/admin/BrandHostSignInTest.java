package ai.mindconnect.agent.admin;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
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

/**
 * Somebody who shapes a brand's namespace signs in under that brand's address with a closed default namespace they
 * are not in: the address bar decides, so {@code GET /} works in the brand's namespace and is no 403.
 */
@SpringBootTest(properties = {
        // The admin's own frame and sign-in, which the app shell replaces where it is on.
        "shell.enabled=false",
        "mindconnect.encryption.secret-key=test-key-32-characters-long-abcd",
        "mindconnect.auth.enabled=true",
        "spring.security.oauth2.client.registration.keycloak.client-id=mc-test",
        "spring.security.oauth2.client.registration.keycloak.client-secret=unused",
        "spring.security.oauth2.client.registration.keycloak.authorization-grant-type=authorization_code",
        "spring.security.oauth2.client.registration.keycloak.redirect-uri={baseUrl}/login/oauth2/code/{registrationId}",
        "spring.security.oauth2.client.registration.keycloak.scope=openid",
        "spring.security.oauth2.client.provider.keycloak.authorization-uri=http://127.0.0.1:9/auth",
        "spring.security.oauth2.client.provider.keycloak.token-uri=http://127.0.0.1:9/token",
        "spring.security.oauth2.client.provider.keycloak.jwk-set-uri=http://127.0.0.1:9/certs",
        "mindconnect.auth.jwt.issuer-uri=http://127.0.0.1:9/realms/test",
        "mindconnect.namespace=mindconnect",
        "mindconnect.email-domain=mindconnect.example",
        "mindconnect.namespace-admins=boss",
        "mindconnect.branding.switch.erni.url-pattern=erni.example.com",
        "mindconnect.branding.switch.erni.namespace.admins=david@erni.example",
        "logging.level.ai.mindconnect.agent.starter.namespace=DEBUG"
})
@AutoConfigureMockMvc
class BrandHostSignInTest {

    private static final String BROWSER = "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8";

    @Autowired
    MockMvc mvc;

    @DynamicPropertySource
    static void tempDataDir(DynamicPropertyRegistry registry) {
        try {
            var dir = Files.createTempDirectory("mc-brand-host-sign-in-test");
            registry.add("mindconnect.data.base-dir", dir::toString);
            registry.add("mindconnect.tools.base-dir", dir::toString);
            registry.add("mindconnect.tools.working-dir-root", dir::toString);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Test
    void a_brand_admin_signs_in_under_the_brands_address_and_works_in_its_namespace() throws Exception {
        MockHttpSession session = signedIn("david", "david@erni.example");
        mvc.perform(get("/").with(request -> {
                    request.setServerName("erni.example.com");
                    return request;
                }).session(session).header(HttpHeaders.ACCEPT, BROWSER))
                .andExpect(status().isSeeOther())
                .andExpect(redirectedUrl("/chat"))
                .andExpect(header().string("X-Mindconnect-Namespace", "erni"));
    }

    /** What the Keycloak login leaves in the session: the sub a UUID, the user name and a verified address. */
    private static MockHttpSession signedIn(String user, String email) {
        var idToken = OidcIdToken.withTokenValue("test").subject(UUID.randomUUID().toString())
                .claim("preferred_username", user).claim("email", email).claim("email_verified", true)
                .issuer("http://127.0.0.1:9/realms/test")
                .issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(600)).build();
        var principal = new DefaultOidcUser(List.of(new SimpleGrantedAuthority("OIDC_USER")), idToken);
        var session = new MockHttpSession();
        session.setAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY, new SecurityContextImpl(
                new OAuth2AuthenticationToken(principal, principal.getAuthorities(), "keycloak")));
        return session;
    }
}
