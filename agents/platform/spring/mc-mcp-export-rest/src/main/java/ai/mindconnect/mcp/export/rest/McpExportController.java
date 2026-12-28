package ai.mindconnect.mcp.export.rest;

import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import ai.mindconnect.agent.api.rest.auth.RequestCaller;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.mcp.export.adapter.jsonrpc.McpExportJsonRpcAdapter;
import ai.mindconnect.mcp.export.domain.UnknownMcpExportException;

/**
 * An MCP export over streamable HTTP: a client posts one message and reads the answer as JSON. There
 * is no stream to open and no session to end, so a GET or DELETE finds no route, which is how a
 * client learns that the server offers neither.
 */
@RestController
public class McpExportController {

    private final McpExportJsonRpcAdapter adapter;
    private final ScopeSupplier scope;

    public McpExportController(McpExportJsonRpcAdapter adapter, ScopeSupplier scope) {
        this.adapter = adapter;
        this.scope = scope;
    }

    @PostMapping(path = "/api/mcp/{name}", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Map<String, Object>> message(@PathVariable String name,
                                                       @RequestBody Map<String, Object> message) {
        return adapter.answer(name, RequestCaller.requireCaller(scope), message)
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.accepted().build());
    }

    @ExceptionHandler(UnknownMcpExportException.class)
    @ResponseStatus(HttpStatus.NOT_FOUND)
    public Map<String, String> unknownExport(UnknownMcpExportException e) {
        return Map.of("error", e.getMessage());
    }
}
