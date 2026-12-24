package ai.mindconnect.shell.demo.app;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.oidcLogin;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrlPattern;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "shell.auth.enabled=true",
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
class ShellSignInTest {

    @Autowired
    private MockMvc mvc;

    @Test
    void aBrowserThatNobodySignedInWithIsSentToTheProvider() throws Exception {
        mvc.perform(get("/crm/contacts").accept(MediaType.TEXT_HTML))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrlPattern("**/oauth2/authorization/acme"));
    }

    @Test
    void aFetchOfTheRendererIsToldThatNobodyIsSignedIn() throws Exception {
        mvc.perform(get("/crm/contacts").accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void theFrameShowsWhoSignedInAndOffersToSignOut() throws Exception {
        mvc.perform(get("/crm/contacts").accept(MediaType.APPLICATION_JSON)
                        .with(oidcLogin().idToken(token -> token
                                .claim("preferred_username", "ada").claim("name", "Ada Lovelace"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.node.header.user.name").value("Ada Lovelace"))
                .andExpect(jsonPath("$.node.header.extras[?(@.id == 'shell-sign-out')].href").value("/shell/sign-out"));
    }

    @Test
    void aModulesFormIsTakenOnlyWithTheTokenOfTheSession() throws Exception {
        String issue = "{\"title\":\"Printer is on fire\"}";

        mvc.perform(post("/issues").contentType(MediaType.APPLICATION_JSON).content(issue)
                        .accept(MediaType.APPLICATION_JSON).with(oidcLogin()))
                .andExpect(status().isForbidden());
        mvc.perform(post("/issues").contentType(MediaType.APPLICATION_JSON).content(issue)
                        .accept(MediaType.APPLICATION_JSON).with(oidcLogin()).with(csrf().asHeader()))
                .andExpect(status().isOk());
    }
}
