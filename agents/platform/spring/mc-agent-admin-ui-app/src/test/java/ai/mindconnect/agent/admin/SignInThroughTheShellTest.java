package ai.mindconnect.agent.admin;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.namespace.domain.NamespaceRole;
import ai.mindconnect.namespace.port.in.NamespaceService;
import ai.mindconnect.shell.contribution.ShellViewer;
import ai.mindconnect.shell.identity.ShellApiTokenService;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.util.List;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.oidcLogin;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.cookie;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "shell.enabled=true",
        "mindconnect.encryption.secret-key=0123456789abcdef0123456789abcdef",
        "mindconnect.data.base-dir=./target/test-data-sign-in",
        "mindconnect.namespace-admins=ada@acme.example",
        "mindconnect.auth.enabled=true",
        "spring.security.oauth2.client.registration.acme.client-id=shell",
        "spring.security.oauth2.client.registration.acme.authorization-grant-type=authorization_code",
        "spring.security.oauth2.client.registration.acme.scope=openid",
        "spring.security.oauth2.client.registration.acme.redirect-uri={baseUrl}/login/oauth2/code/{registrationId}",
        "spring.security.oauth2.client.provider.acme.authorization-uri=https://id.example.com/authorize",
        "spring.security.oauth2.client.provider.acme.token-uri=https://id.example.com/token",
        "spring.security.oauth2.client.provider.acme.jwk-set-uri=https://id.example.com/keys",
        "spring.security.oauth2.client.provider.acme.user-info-uri=https://id.example.com/userinfo",
        "spring.security.oauth2.client.provider.acme.user-name-attribute=sub"})
@AutoConfigureMockMvc
class SignInThroughTheShellTest {

    private static final RequestPostProcessor ADA = oidcLogin().idToken(token -> token
            .claim("preferred_username", "ada").claim("name", "Ada Lovelace")
            .claim("email", "ada@acme.example").claim("email_verified", true));

    private static final RequestPostProcessor STRANGER = oidcLogin().idToken(token -> token
            .claim("preferred_username", "stranger").claim("name", "A Stranger")
            .claim("email", "stranger@elsewhere.example").claim("email_verified", true));

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ShellApiTokenService tokens;

    @Autowired
    private LocalManagementRuntime runtime;

    @Test
    void aBrowserThatNobodySignedInWithLandsOnTheShellsSignInPage() throws Exception {
        mvc.perform(get("/admin/agents").accept(MediaType.TEXT_HTML))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/shell/sign-in"));
        mvc.perform(get("/shell/sign-in").accept(MediaType.TEXT_HTML))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("href=\"/oauth2/authorization/acme\"")));
    }

    @Test
    void whoSignedOutToComeBackAsSomebodyElseGoesStraightToTheProviderOnce() throws Exception {
        mvc.perform(get("/admin/agents").accept(MediaType.TEXT_HTML).cookie(new Cookie("mc-relogin", "1")))
                .andExpect(redirectedUrl("/oauth2/authorization/acme"))
                .andExpect(cookie().maxAge("mc-relogin", 0));
    }

    @Test
    void whoIsInNoNamespaceIsTurnedAwayAndCanStillSignOutByEitherAddress() throws Exception {
        mvc.perform(get("/admin/agents").accept(MediaType.TEXT_HTML).with(STRANGER))
                .andExpect(redirectedUrl("/no-access"));
        for (String signOut : List.of("/shell/sign-out", "/admin/logout")) {
            mvc.perform(get(signOut).accept(MediaType.TEXT_HTML).with(STRANGER))
                    .andExpect(redirectedUrl("/"));
        }
    }

    @Test
    void whoSignsInAtTheShellIsMindconnectsUserOnMindconnectsScreens() throws Exception {
        mvc.perform(get("/admin/agents").accept(MediaType.APPLICATION_JSON).with(ADA))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Frame-Options", "SAMEORIGIN"))
                .andExpect(jsonPath("$.node.header.user.name").value("Ada Lovelace"))
                .andExpect(jsonPath("$.node.header.extras[?(@.id == 'shell-sign-out')].href").value("/shell/sign-out"));
        mvc.perform(get("/shell/users").accept(MediaType.APPLICATION_JSON).with(ADA))
                .andExpect(jsonPath("$.node.content.rows[*].data.name", hasItem("Ada Lovelace")));
    }

    @Test
    void aTokenFromTheShellsAccountIsTakenByTheRestApis() throws Exception {
        mvc.perform(get("/shell/users").accept(MediaType.APPLICATION_JSON).with(ADA)).andExpect(status().isOk());
        String secret = tokens.issue(new ShellViewer("ada", "Ada Lovelace"), "nightly export").secret();

        mvc.perform(get("/api/shell/viewer").header("Authorization", "Bearer " + secret))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value("ada"));
        mvc.perform(get("/api/shell/viewer").header("Authorization", "Bearer mct_unknown"))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/v1/models")).andExpect(status().isUnauthorized());
    }

    @Test
    void aMemberWhoIsNoAdminHasTheChatAndTheOwnAccountButNoneOfTheAdminsScreens() throws Exception {
        NamespaceService namespaces = runtime.namespaceService();
        Namespace guild = new Namespace("guild");
        if (namespaces.findNamespace(guild).isEmpty()) {
            namespaces.create(guild.value(), "Guild", UserId.of("ada"));
            namespaces.invite(guild, UserId.of("ada"), namespaces.address("bob"), NamespaceRole.USER);
        }
        RequestPostProcessor bob = oidcLogin().idToken(token -> token
                .claim("preferred_username", "bob").claim("name", "Bob"));

        for (String open : List.of("/chat", "/shell/account")) {
            mvc.perform(get(open).header("X-Mindconnect-Namespace", guild.value()).with(bob)
                            .accept(MediaType.APPLICATION_JSON))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.node.id").value("shell"));
        }
        for (String closed : List.of("/admin/agents", "/admin/tools", "/shell/users")) {
            mvc.perform(get(closed).header("X-Mindconnect-Namespace", guild.value()).with(bob)
                            .accept(MediaType.APPLICATION_JSON))
                    .andExpect(status().isForbidden());
        }
    }

    @Test
    void theAdminsAddressStillLeadsToTheAgents() throws Exception {
        mvc.perform(get("/admin").accept(MediaType.APPLICATION_JSON).with(ADA))
                .andExpect(header().string("Location", "/admin/agents"));
    }
}
