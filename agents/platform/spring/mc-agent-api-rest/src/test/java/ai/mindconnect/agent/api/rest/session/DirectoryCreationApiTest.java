package ai.mindconnect.agent.api.rest.session;

import static ai.mindconnect.agent.api.rest.controller.ApiRuntime.ALICE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.file.Files;
import java.nio.file.Path;

import ai.mindconnect.agent.api.rest.controller.ApiRuntime;
import ai.mindconnect.agent.api.rest.controller.SessionDirectoryApiController;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

/** A folder to work in is created over REST inside the directory the caller names, and a name that is a path is refused. */
class DirectoryCreationApiTest {

    @TempDir
    Path dir;

    @Test
    void aFolderIsCreatedInsideTheNamedDirectoryAndAnsweredAsAListing() throws Exception {
        Path parent = Files.createDirectories(dir.resolve("work"));
        try (ApiRuntime api = new ApiRuntime(dir)) {
            api.actAs(ALICE);
            MockMvc mvc = api.mvc(new SessionDirectoryApiController(api.runtime));

            mvc.perform(post("/api/directories").contentType(MediaType.APPLICATION_JSON)
                            .content("{\"parent\":\"" + parent + "\",\"name\":\"project\"}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.current").value(parent.resolve("project").toString()))
                    .andExpect(jsonPath("$.parent").value(parent.toString()));
            assertThat(parent.resolve("project")).isDirectory();

            mvc.perform(post("/api/directories").contentType(MediaType.APPLICATION_JSON)
                            .content("{\"parent\":\"" + parent + "\",\"name\":\"a/b\"}"))
                    .andExpect(status().isBadRequest());
            assertThat(parent.resolve("a")).doesNotExist();
        }
    }
}
