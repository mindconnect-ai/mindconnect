package ai.mindconnect.shell.demo.app;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {"shell.auth.enabled=false", "shell.auth.dev-user=grace"})
@AutoConfigureMockMvc
class ShellWithoutSignInTest {

    @Autowired
    private MockMvc mvc;

    @Test
    void everybodyIsTheConfiguredUserAndNobodyIsOfferedToSignOut() throws Exception {
        mvc.perform(get("/crm/contacts").accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.node.header.user.name").value("grace"))
                .andExpect(jsonPath("$.node.header.extras[?(@.id == 'shell-sign-out')]").isEmpty());
    }

    @Test
    void theOneUserEverybodyIsCountsAsSignedIn() throws Exception {
        mvc.perform(get("/shell/users").accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.node.content.rows[0].data.name").value("grace"));
    }
}
