package ai.mindconnect.mcp.export.rest;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.ToolOutput;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.mcp.export.adapter.jsonrpc.McpExportJsonRpcAdapter;
import ai.mindconnect.mcp.export.domain.McpExportedTool;
import ai.mindconnect.mcp.export.domain.UnknownMcpExportException;
import ai.mindconnect.mcp.export.port.in.McpExportService;

/** The endpoint as an MCP client meets it: one message posted, the answer as JSON, for the signed-in caller. */
class McpExportControllerTest {

    /** Lists one tool named after the caller, so the answer shows whose call it was. */
    private static final McpExportService EXPORTS = new McpExportService() {
        @Override
        public List<McpExportedTool> tools(String export, UserId caller) {
            if (!export.equals("office")) {
                throw new UnknownMcpExportException(export);
            }
            return List.of(new McpExportedTool(
                    new ToolDefinition("tool_of_" + caller.value(), "Reads.", Map.of("type", "object")), false));
        }

        @Override
        public ToolOutput.Completed call(String export, UserId caller, ToolCall call) {
            return new ToolOutput.Completed("ran " + call.toolName(), false);
        }
    };

    private static MockMvc mvc(Scope scope) {
        return MockMvcBuilders.standaloneSetup(new McpExportController(new McpExportJsonRpcAdapter(() -> EXPORTS),
                ScopeSupplier.withHome(scope))).build();
    }

    private final MockMvc mvc = mvc(Scope.of(new Namespace("test"), UserId.of("ada")));

    @Test
    void a_request_is_answered_as_json_for_the_signed_in_caller() throws Exception {
        mvc.perform(post("/api/mcp/office").contentType(MediaType.APPLICATION_JSON)
                        .accept(MediaType.APPLICATION_JSON, MediaType.TEXT_EVENT_STREAM)
                        .content("{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"tools/list\"}"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.id").value(1))
                .andExpect(jsonPath("$.result.tools[0].name").value("tool_of_ada"));
    }

    @Test
    void a_notification_is_accepted_without_a_body() throws Exception {
        mvc.perform(post("/api/mcp/office").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"jsonrpc\":\"2.0\",\"method\":\"notifications/initialized\"}"))
                .andExpect(status().isAccepted())
                .andExpect(content().string(""));
    }

    @Test
    void a_name_no_export_has_is_not_found_and_nobody_signed_in_is_unauthorized() throws Exception {
        String list = "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"tools/list\"}";
        mvc.perform(post("/api/mcp/nowhere").contentType(MediaType.APPLICATION_JSON).content(list))
                .andExpect(status().isNotFound());
        mvc(Scope.of(new Namespace("test"))).perform(post("/api/mcp/office").contentType(MediaType.APPLICATION_JSON).content(list))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void there_is_no_stream_to_open() throws Exception {
        mvc.perform(get("/api/mcp/office").accept(MediaType.TEXT_EVENT_STREAM))
                .andExpect(status().isMethodNotAllowed());
    }
}
