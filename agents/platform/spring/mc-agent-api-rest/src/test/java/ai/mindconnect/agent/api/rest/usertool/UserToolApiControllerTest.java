package ai.mindconnect.agent.api.rest.usertool;

import static ai.mindconnect.agent.api.rest.controller.ApiRuntime.ALICE;
import static ai.mindconnect.agent.api.rest.controller.ApiRuntime.BOB;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.file.Path;

import ai.mindconnect.agent.api.rest.config.HostJson;
import ai.mindconnect.agent.api.rest.controller.ApiRuntime;
import org.hamcrest.Matchers;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

/** A caller's own tools over REST: added from what the namespace offers, changed and removed by the caller alone. */
class UserToolApiControllerTest {

    @TempDir
    Path dir;

    private ApiRuntime api;
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        api = new ApiRuntime(dir);
        mvc = api.mvc(new UserToolApiController(api.runtime));
    }

    @AfterEach
    void tearDown() {
        api.close();
    }

    private String added(String body) throws Exception {
        String answer = mvc.perform(post("/api/user-tools").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return HostJson.MAPPER.readTree(answer).get("id").asText();
    }

    @Test
    void theOffersNameSingleToolsAndSetsOfThem() throws Exception {
        api.actAs(ALICE);

        mvc.perform(get("/api/user-tools/offers")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data[?(@.toolName=='file_read')].set").value(false))
                .andExpect(jsonPath("$.data[?(@.toolName=='group:files')].set").value(true))
                .andExpect(jsonPath("$.data[?(@.toolName=='group:files')].tools[*]", Matchers.hasItem("file_read")));
    }

    @Test
    void aCallerAddsChangesAndRemovesTheirOwnTool() throws Exception {
        api.actAs(ALICE);
        String id = added("{\"toolName\":\"file_read\",\"alias\":\"read_notes\",\"needsApproval\":true}");

        mvc.perform(get("/api/user-tools")).andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].name").value("read_notes"))
                .andExpect(jsonPath("$.data[0].toolName").value("file_read"))
                .andExpect(jsonPath("$.data[0].enabled").value(true))
                .andExpect(jsonPath("$.data[0].needsApproval").value(true));

        mvc.perform(put("/api/user-tools/{id}", id).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"description\":\"My notes.\",\"enabled\":false}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("file_read"))
                .andExpect(jsonPath("$.alias").value(Matchers.nullValue()))
                .andExpect(jsonPath("$.description").value("My notes."))
                .andExpect(jsonPath("$.enabled").value(false))
                .andExpect(jsonPath("$.needsApproval").value(false));

        mvc.perform(delete("/api/user-tools/{id}", id)).andExpect(status().isNoContent());
        mvc.perform(get("/api/user-tools")).andExpect(jsonPath("$.data.length()").value(0));
        mvc.perform(get("/api/user-tools/{id}", id)).andExpect(status().isNotFound());
    }

    @Test
    void aToolTheNamespaceDoesNotOfferAndANameTakenTwiceAreRefused() throws Exception {
        api.actAs(ALICE);
        added("{\"toolName\":\"file_read\"}");

        mvc.perform(post("/api/user-tools").contentType(MediaType.APPLICATION_JSON).content("{\"toolName\":\"bash\"}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("invalid"));
        mvc.perform(post("/api/user-tools").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/user-tools").contentType(MediaType.APPLICATION_JSON)
                .content("{\"toolName\":\"file_read\"}")).andExpect(status().is4xxClientError());
    }

    @Test
    void anotherUsersToolIsNotFoundAndStaysAsItWas() throws Exception {
        api.actAs(ALICE);
        String alices = added("{\"toolName\":\"file_read\"}");

        api.actAs(BOB);
        mvc.perform(get("/api/user-tools")).andExpect(jsonPath("$.data.length()").value(0));
        mvc.perform(get("/api/user-tools/{id}", alices)).andExpect(status().isNotFound());
        mvc.perform(put("/api/user-tools/{id}", alices).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isNotFound());
        mvc.perform(delete("/api/user-tools/{id}", alices)).andExpect(status().isNotFound());

        api.actAs(ALICE);
        mvc.perform(get("/api/user-tools/{id}", alices)).andExpect(status().isOk());
    }
}
