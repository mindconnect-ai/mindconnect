package ai.mindconnect.demo.mcp;

import java.util.Map;

import io.modelcontextprotocol.json.McpJsonDefaults;
import io.modelcontextprotocol.json.McpJsonMapper;
import io.modelcontextprotocol.server.McpServer;
import io.modelcontextprotocol.server.transport.StdioServerTransportProvider;
import io.modelcontextprotocol.spec.McpSchema;

/**
 * A small MCP server over stdio for the demos, written with the MCP Java SDK: one tool that looks up the
 * status of an order in a fixed list. Needs neither network nor {@code npx}: a demo starts it with the
 * {@code java} that runs the demo and the demo's own class path.
 */
public final class OrderMcpServer {

    private static final Map<String, String> STATUS_BY_ORDER = Map.of(
            "A-1001", "shipped on 2026-11-27, arrives on 2026-12-01",
            "A-1002", "packed, ships tomorrow",
            "A-1003", "cancelled by the customer");

    private OrderMcpServer() {
    }

    /** Serves until its client closes standard input; standard output belongs to the protocol. */
    public static void main(String[] args) {
        McpJsonMapper json = McpJsonDefaults.getMapper();
        McpServer.sync(new StdioServerTransportProvider(json))
                .serverInfo("orders", "1.0")
                .capabilities(McpSchema.ServerCapabilities.builder().tools(false).build())
                .toolCall(McpSchema.Tool.builder()
                                .name("order_status")
                                .description("The status of an order, by its number such as A-1001.")
                                .inputSchema(json, """
                                        {"type": "object",
                                         "properties": {"order": {"type": "string", "description": "the order number"}},
                                         "required": ["order"]}""")
                                .build(),
                        (exchange, request) -> McpSchema.CallToolResult.builder()
                                .addTextContent(STATUS_BY_ORDER.getOrDefault(String.valueOf(request.arguments().get("order")),
                                        "no such order"))
                                .build())
                .build();
    }
}
