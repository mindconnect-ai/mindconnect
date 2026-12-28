package ai.mindconnect.mcp.export.adapter.jsonrpc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.ToolOutput;
import ai.mindconnect.mcp.export.domain.McpExportedTool;
import ai.mindconnect.mcp.export.domain.UnknownMcpExportException;
import ai.mindconnect.mcp.export.port.in.McpExportService;

/** What an MCP client sends an export, and what it reads back: the messages of a server of tools. */
class McpExportJsonRpcAdapterTest {

    private static final UserId ADA = UserId.of("ada");

    private final List<ToolCall> called = new CopyOnWriteArrayList<>();
    private final McpExportJsonRpcAdapter adapter = new McpExportJsonRpcAdapter(() -> new McpExportService() {
        @Override
        public List<McpExportedTool> tools(String export, UserId caller) {
            requireOffice(export);
            return List.of(
                    new McpExportedTool(new ToolDefinition("read", "Reads.", Map.of("type", "object")), false),
                    new McpExportedTool(new ToolDefinition("write", "Writes.", Map.of("type", "object")), true));
        }

        @Override
        public ToolOutput.Completed call(String export, UserId caller, ToolCall call) {
            requireOffice(export);
            called.add(call);
            return new ToolOutput.Completed(call.toolName().equals("read") ? "read it" : "Error: no", !call.toolName().equals("read"));
        }

        private void requireOffice(String export) {
            if (!export.equals("office")) {
                throw new UnknownMcpExportException(export);
            }
        }
    });

    private Map<String, Object> result(Map<String, Object> message) {
        Map<String, Object> response = adapter.answer("office", ADA, message).orElseThrow();
        assertThat(response).containsEntry("jsonrpc", "2.0").containsEntry("id", message.get("id"));
        @SuppressWarnings("unchecked")
        Map<String, Object> result = (Map<String, Object>) response.get("result");
        return result;
    }

    @Test
    void a_client_that_connects_is_told_the_revision_it_asked_for_and_that_tools_are_served() {
        Map<String, Object> result = result(Map.of("jsonrpc", "2.0", "id", 1, "method", "initialize",
                "params", Map.of("protocolVersion", "2025-06-18", "capabilities", Map.of())));

        assertThat(result).containsEntry("protocolVersion", "2025-06-18")
                .containsEntry("capabilities", Map.of("tools", Map.of()));
        assertThat(result.get("serverInfo")).isEqualTo(Map.of("name", "mindconnect/office", "version", "1"));
    }

    @Test
    void a_revision_not_answered_is_offered_the_newest() {
        assertThat(result(Map.of("jsonrpc", "2.0", "id", 1, "method", "initialize",
                "params", Map.of("protocolVersion", "1999-01-01")))).containsEntry("protocolVersion", "2025-11-25");
    }

    @Test
    void the_tools_are_listed_with_their_schema_and_whether_they_only_read() {
        assertThat(result(Map.of("jsonrpc", "2.0", "id", "a", "method", "tools/list"))).containsEntry("tools", List.of(
                Map.of("name", "read", "description", "Reads.", "inputSchema", Map.of("type", "object"),
                        "annotations", Map.of("readOnlyHint", true)),
                Map.of("name", "write", "description", "Writes.", "inputSchema", Map.of("type", "object"),
                        "annotations", Map.of("readOnlyHint", false))));
    }

    @Test
    void a_call_is_run_with_its_arguments_and_a_failed_one_is_an_error_the_model_reads() {
        assertThat(result(Map.of("jsonrpc", "2.0", "id", 7, "method", "tools/call",
                "params", Map.of("name", "read", "arguments", Map.of("path", "a.txt")))))
                .isEqualTo(Map.of("content", List.of(Map.of("type", "text", "text", "read it")), "isError", false));
        assertThat(called).containsExactly(ToolCall.of("7", "read", Map.of("path", "a.txt")));

        assertThat(result(Map.of("jsonrpc", "2.0", "id", 8, "method", "tools/call", "params", Map.of("name", "write"))))
                .isEqualTo(Map.of("content", List.of(Map.of("type", "text", "text", "Error: no")), "isError", true));
    }

    @Test
    void a_notification_gets_no_answer_and_a_method_not_served_an_error() {
        assertThat(adapter.answer("office", ADA, Map.of("jsonrpc", "2.0", "method", "notifications/initialized"))).isEmpty();
        assertThat(adapter.answer("office", ADA, Map.of("jsonrpc", "2.0", "id", 2, "method", "resources/list")).orElseThrow())
                .containsEntry("error", Map.of("code", -32601, "message", "Method not found: resources/list"));
        assertThat(adapter.answer("office", ADA, Map.of("jsonrpc", "2.0", "id", 3, "method", "tools/call")).orElseThrow())
                .containsEntry("error", Map.of("code", -32602, "message", "tools/call needs the tool's name"));
        assertThat(result(Map.of("jsonrpc", "2.0", "id", 4, "method", "ping"))).isEmpty();
    }

    @Test
    void a_name_no_export_has_fails_when_the_client_connects() {
        assertThatThrownBy(() -> adapter.answer("nowhere", ADA, Map.of("jsonrpc", "2.0", "id", 1, "method", "initialize")))
                .isInstanceOf(UnknownMcpExportException.class);
    }
}
