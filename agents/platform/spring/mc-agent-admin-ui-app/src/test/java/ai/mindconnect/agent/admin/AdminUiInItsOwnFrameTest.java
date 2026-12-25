package ai.mindconnect.agent.admin;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * With {@code shell.enabled=false} the admin UI frames itself: its layout around the screens, its document, and
 * its entry addresses, none of them the app shell's.
 */
@SpringBootTest(properties = {
        "shell.enabled=false",
        "mindconnect.encryption.secret-key=test-key-32-characters-long-abcd",
        "mindconnect.auth.enabled=false"})
@AutoConfigureMockMvc
class AdminUiInItsOwnFrameTest {

    @DynamicPropertySource
    static void tempDataDir(DynamicPropertyRegistry registry) {
        try {
            var dir = Files.createTempDirectory("mc-own-frame-test");
            registry.add("mindconnect.data.base-dir", dir::toString);
            registry.add("mindconnect.tools.base-dir", dir::toString);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Autowired
    MockMvc mvc;

    @Test
    void theScreensOfTheAdminAndTheChatComeInTheAdminLayout() throws Exception {
        for (String screen : new String[] {"/admin/agents", "/chat", "/workflow-admin"}) {
            mvc.perform(get(screen).accept(MediaType.APPLICATION_JSON))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.node.id").value("admin-layout"))
                    .andExpect(jsonPath("$.node.menu.id").value("app-menu"));
        }
    }

    @Test
    void aBrowserGetsTheAdminsDocumentAndItsEntryAddresses() throws Exception {
        mvc.perform(get("/admin/agents").header(HttpHeaders.ACCEPT, MediaType.TEXT_HTML_VALUE))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("/js/app.js")));
        mvc.perform(get("/").header(HttpHeaders.ACCEPT, MediaType.TEXT_HTML_VALUE))
                .andExpect(status().isSeeOther())
                .andExpect(header().string(HttpHeaders.LOCATION, "/chat"));
        mvc.perform(get("/login").header(HttpHeaders.ACCEPT, MediaType.TEXT_HTML_VALUE))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("id=\"brand-title\"")));
    }

    @Test
    void theAppShellsOwnScreensAreNotThere() throws Exception {
        mvc.perform(get("/shell/account").accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isNotFound());
    }
}
