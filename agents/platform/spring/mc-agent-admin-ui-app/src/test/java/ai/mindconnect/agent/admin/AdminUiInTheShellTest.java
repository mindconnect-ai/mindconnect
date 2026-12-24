package ai.mindconnect.agent.admin;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "shell.enabled=true",
        "mindconnect.encryption.secret-key=0123456789abcdef0123456789abcdef",
        "mindconnect.data.base-dir=./target/test-data",
        "mindconnect.auth.dev-user=ada"})
@AutoConfigureMockMvc
class AdminUiInTheShellTest {

    @Autowired
    private MockMvc mvc;

    @ParameterizedTest
    @ValueSource(strings = {"/chat", "/admin/agents", "/admin/llm-configs", "/admin/tools", "/workflow-admin",
            "/admin/extensions"})
    void aScreenOfMindconnectComesInTheShellsFrame(String screen) throws Exception {
        mvc.perform(get(screen).accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.node.id").value("shell"))
                .andExpect(jsonPath("$.node.header.user.name").value("ada"))
                .andExpect(jsonPath("$.node.header.extras[*].label", hasItem("Agents")));
    }

    @Test
    void theShellsPeopleAreMindconnectsUsers() throws Exception {
        mvc.perform(get("/shell/users").accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.node.content.rows[*].data.id", hasItem("ada")));
    }

    @Test
    void theDocumentIsTheShellsAndInstallsWhatMindconnectsScreensNeed() throws Exception {
        mvc.perform(get("/").accept(MediaType.TEXT_HTML))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("<title>Mindconnect Agent Runtime</title>")))
                .andExpect(content().string(containsString("\"/js/mindconnect-installer.js\"")))
                .andExpect(content().string(containsString("href=\"/css/chat-ui.css\"")))
                .andExpect(content().string(not(containsString("/js/app.js"))));
    }

    @Test
    void theShellsHeaderShowsWhatTheAdminsHeaderShows() throws Exception {
        mvc.perform(get("/admin/agents").accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.node.header.extras[*].id", hasItem("user-stream")))
                .andExpect(jsonPath("$.node.header.extras[*].id", hasItem("namespace-switch")))
                .andExpect(jsonPath("$.activeStreams[*].channelId", hasItem("user-stream")))
                .andExpect(jsonPath("$.activeStreams[*].channelId", hasItem("shell-stream")));
    }

    @Test
    void theShellsNavigationIsTheAdminsMenuForThePage() throws Exception {
        mvc.perform(get("/admin/tools").accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.node.header.extras[?(@.cssClass == 'shell-app active')].label").value("Settings"))
                .andExpect(jsonPath("$.node.menu.items[*].id", hasItem("nav-group-tools")))
                .andExpect(jsonPath("$.node.menu.items[*].id", hasItem("nav-install")))
                .andExpect(jsonPath("$.node.menu.items[*].id", not(hasItem("nav-back"))));
        mvc.perform(get("/chat").accept(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.node.menu.items[*].id", hasItem("nav-chat")))
                .andExpect(jsonPath("$.node.menu.items[*].id", not(hasItem("nav-group-tools"))));
    }
}
