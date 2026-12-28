package ai.mindconnect.mcp.export.adapter.jsonrpc;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolOutput;
import ai.mindconnect.mcp.export.domain.McpExportedTool;
import ai.mindconnect.mcp.export.domain.UnknownMcpExportException;
import ai.mindconnect.mcp.export.port.in.McpExportService;

/**
 * One MCP message for an export, answered: the part of the protocol a server of tools needs, on the
 * parsed JSON, so that every web framework serves it with a few lines. It keeps nothing between two
 * messages and sends none of its own — no session id, no stream — which a client of streamable HTTP
 * accepts from a server that has no state.
 */
public final class McpExportJsonRpcAdapter {

    /** The revisions answered, the newest first; a client that asks for another is offered the newest. */
    static final List<String> PROTOCOL_VERSIONS = List.of("2025-11-25", "2025-06-18", "2025-03-26");

    private static final int METHOD_NOT_FOUND = -32601;
    private static final int INVALID_PARAMS = -32602;

    private final Supplier<McpExportService> exports;

    public McpExportJsonRpcAdapter(Supplier<McpExportService> exports) {
        this.exports = exports;
    }

    /**
     * @param message one JSON-RPC message as the client sent it
     * @return the response; empty for a notification or a response of the client, which get none
     * @throws UnknownMcpExportException for a name no export has
     */
    public Optional<Map<String, Object>> answer(String export, UserId caller, Map<String, Object> message) {
        if (!(message.get("method") instanceof String method) || !message.containsKey("id")) {
            return Optional.empty();
        }
        Object id = message.get("id");
        Map<?, ?> params = message.get("params") instanceof Map<?, ?> given ? given : Map.of();
        return Optional.of(switch (method) {
            case "initialize" -> result(id, initialized(export, caller, params));
            case "ping" -> result(id, Map.of());
            case "tools/list" -> result(id, Map.of("tools",
                    exports.get().tools(export, caller).stream().map(McpExportJsonRpcAdapter::listed).toList()));
            case "tools/call" -> params.get("name") instanceof String name
                    ? result(id, called(export, caller, id, name, params.get("arguments")))
                    : error(id, INVALID_PARAMS, "tools/call needs the tool's name");
            default -> error(id, METHOD_NOT_FOUND, "Method not found: " + method);
        });
    }

    private Map<String, Object> initialized(String export, UserId caller, Map<?, ?> params) {
        // Asked for its tools so that a name no export has fails here, where a client connects.
        exports.get().tools(export, caller);
        Object asked = params.get("protocolVersion");
        return Map.of("protocolVersion", PROTOCOL_VERSIONS.contains(asked) ? asked : PROTOCOL_VERSIONS.get(0),
                "capabilities", Map.of("tools", Map.of()),
                "serverInfo", Map.of("name", "mindconnect/" + export, "version", "1"));
    }

    private static Map<String, Object> listed(McpExportedTool tool) {
        Map<String, Object> listed = new LinkedHashMap<>();
        listed.put("name", tool.definition().name());
        if (tool.definition().description() != null) {
            listed.put("description", tool.definition().description());
        }
        listed.put("inputSchema", tool.definition().parametersSchema());
        listed.put("annotations", Map.of("readOnlyHint", !tool.changesThings()));
        return listed;
    }

    private Map<String, Object> called(String export, UserId caller, Object id, String name, Object arguments) {
        Map<String, Object> given = new LinkedHashMap<>();
        if (arguments instanceof Map<?, ?> map) {
            map.forEach((key, value) -> given.put(String.valueOf(key), value));
        }
        ToolOutput.Completed completed = exports.get().call(export, caller, ToolCall.of(String.valueOf(id), name, given));
        return Map.of("content", List.of(Map.of("type", "text", "text", completed.text())),
                "isError", completed.failed());
    }

    private static Map<String, Object> result(Object id, Map<String, Object> result) {
        return response(id, "result", result);
    }

    private static Map<String, Object> error(Object id, int code, String message) {
        return response(id, "error", Map.of("code", code, "message", message));
    }

    private static Map<String, Object> response(Object id, String key, Object value) {
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("jsonrpc", "2.0");
        response.put("id", id);
        response.put(key, value);
        return response;
    }
}
