package ai.mindconnect.agent.api.rest.mcp;

import static ai.mindconnect.agent.api.rest.controller.ApiRuntime.ALICE;
import static ai.mindconnect.agent.api.rest.controller.ApiRuntime.CAROL;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.file.Path;

import ai.mindconnect.agent.api.rest.controller.ApiRuntime;
import ai.mindconnect.mcp.gateway.plugin.McpGatewayPlugin;
import org.hamcrest.Matchers;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

/**
 * MCP servers over REST against the gateway itself: who manages the namespace registers a server, its secret
 * never leaves again, and the gateway refuses everybody else.
 */
class McpServerApiControllerTest {

    private static final String GITHUB = "{\"displayName\":\"GitHub\",\"toolNamePrefix\":\"gh\",\"target\":"
            + "{\"type\":\"http\",\"url\":\"http://localhost:9/github\",\"headers\":{\"Authorization\":\"Bearer s3cret\"}}}";

    @TempDir
    Path dir;

    private ApiRuntime api;
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        api = new ApiRuntime(dir, new McpGatewayPlugin());
        mvc = api.mvc(new McpServerApiController(api.runtime));
    }

    @AfterEach
    void tearDown() {
        api.close();
    }

    @Test
    void aManagerRegistersChangesAndRemovesAServerAndItsSecretNeverLeaves() throws Exception {
        api.actAs(CAROL);
        mvc.perform(put("/api/mcp-servers/{id}", "github").contentType(MediaType.APPLICATION_JSON).content(GITHUB))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value("github"))
                .andExpect(jsonPath("$.enabled").value(true))
                .andExpect(jsonPath("$.toolCount").value(0))
                .andExpect(jsonPath("$.target.type").value("http"))
                .andExpect(jsonPath("$.target.headers.Authorization").value("***"))
                .andExpect(content().string(Matchers.not(Matchers.containsString("s3cret"))));
        mvc.perform(get("/api/mcp-servers")).andExpect(jsonPath("$.data[*].id", Matchers.contains("github")))
                .andExpect(content().string(Matchers.not(Matchers.containsString("s3cret"))));

        mvc.perform(put("/api/mcp-servers/{id}", "github").contentType(MediaType.APPLICATION_JSON)
                        .content(GITHUB.replace("Bearer s3cret", "***").replace("\"GitHub\"", "\"Work\"")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.displayName").value("Work"));
        mvc.perform(put("/api/mcp-servers/{id}", "github").contentType(MediaType.APPLICATION_JSON)
                        .content(GITHUB.replace("\"gh\"", "\"git\"")))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("invalid"));
        mvc.perform(get("/api/mcp-servers/{id}/tools", "github")).andExpect(status().isOk())
                .andExpect(jsonPath("$.tools.length()").value(0));

        mvc.perform(delete("/api/mcp-servers/{id}", "github")).andExpect(status().isNoContent());
        mvc.perform(get("/api/mcp-servers/{id}", "github")).andExpect(status().isNotFound());
    }

    @Test
    void whoDoesNotManageTheNamespaceRegistersNothing() throws Exception {
        api.actAs(ALICE);

        mvc.perform(put("/api/mcp-servers/{id}", "github").contentType(MediaType.APPLICATION_JSON).content(GITHUB))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("forbidden"));
        mvc.perform(get("/api/mcp-servers/catalog")).andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("not_configured"));
    }
}
