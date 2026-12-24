package ai.mindconnect.agent.api.rest.tool;

import static ai.mindconnect.agent.api.rest.controller.ApiRuntime.ALICE;
import static ai.mindconnect.agent.api.rest.controller.ApiRuntime.CAROL;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.file.Path;

import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.plugin.subagent.SubAgentPlugin;
import ai.mindconnect.agent.api.rest.controller.ApiRuntime;
import org.hamcrest.Matchers;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

/**
 * The tool catalog over REST: every user of the namespace reads it, only who manages the namespace changes a
 * tool's settings or runs a tool for a test.
 */
class ToolApiControllerTest {

    private static final String TOOL = "get_current_datetime";

    @TempDir
    Path dir;

    private ApiRuntime api;
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        api = new ApiRuntime(dir);
        mvc = api.mvc(new ToolApiController(api.runtime));
    }

    @AfterEach
    void tearDown() {
        api.close();
    }

    @Test
    void aUserReadsTheCatalogWithWhatAModelIsToldAboutEachTool() throws Exception {
        api.actAs(ALICE);

        mvc.perform(get("/api/tools")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data[*].name", Matchers.hasItems(TOOL, "file_read")))
                .andExpect(jsonPath("$.data[?(@.name=='" + TOOL + "')].group").value("utilities"))
                .andExpect(jsonPath("$.data[?(@.name=='" + TOOL + "')].enabled").value(true))
                .andExpect(jsonPath("$.data[?(@.group=='agents')].name", Matchers.hasItems(
                        SubAgentPlugin.catalogued().stream().map(ToolDefinition::name).toArray())));
        mvc.perform(get("/api/tools/{name}", TOOL)).andExpect(status().isOk())
                .andExpect(jsonPath("$.description").isNotEmpty())
                .andExpect(jsonPath("$.parametersSchema.type").value("object"));
        mvc.perform(get("/api/tools/{name}", "no_such_tool")).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("not_found"));
    }

    @Test
    void onlyWhoManagesTheNamespaceChangesAToolsSettings() throws Exception {
        String switchedOff = "{\"enabled\":false,\"description\":\" Tells the time. \"}";
        api.actAs(ALICE);
        mvc.perform(put("/api/tools/{name}/settings", TOOL).contentType(MediaType.APPLICATION_JSON).content(switchedOff))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("forbidden"));
        mvc.perform(delete("/api/tools/{name}/settings", TOOL)).andExpect(status().isForbidden());

        api.actAs(CAROL);
        mvc.perform(put("/api/tools/{name}/settings", TOOL).contentType(MediaType.APPLICATION_JSON).content(switchedOff))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.enabled").value(false))
                .andExpect(jsonPath("$.description").value("Tells the time."));
        mvc.perform(get("/api/tools/{name}", TOOL))
                .andExpect(jsonPath("$.enabled").value(false))
                .andExpect(jsonPath("$.description").isNotEmpty());

        mvc.perform(delete("/api/tools/{name}/settings", TOOL)).andExpect(status().isNoContent());
        mvc.perform(get("/api/tools/{name}/settings", TOOL))
                .andExpect(jsonPath("$.enabled").value(Matchers.nullValue()))
                .andExpect(jsonPath("$.description").value(Matchers.nullValue()));
        mvc.perform(get("/api/tools/{name}", TOOL)).andExpect(jsonPath("$.enabled").value(true));
        mvc.perform(put("/api/tools/{name}/settings", "no_such_tool").contentType(MediaType.APPLICATION_JSON)
                .content(switchedOff)).andExpect(status().isNotFound());
    }

    @Test
    void aTestRunsTheToolForWhoManagesTheNamespaceAndIsRefusedToAnyoneElse() throws Exception {
        api.actAs(ALICE);
        mvc.perform(post("/api/tools/{name}/test", TOOL).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isForbidden());

        api.actAs(CAROL);
        mvc.perform(post("/api/tools/{name}/test", TOOL).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ok").value(true))
                .andExpect(jsonPath("$.text").isNotEmpty())
                .andExpect(jsonPath("$.error").value(Matchers.nullValue()));
        mvc.perform(post("/api/tools/{name}/test", "file_read").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"path\":\"/no/such/file\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.text").isNotEmpty());
        mvc.perform(post("/api/tools/{name}/test", "no_such_tool")).andExpect(status().isNotFound());
    }
}
