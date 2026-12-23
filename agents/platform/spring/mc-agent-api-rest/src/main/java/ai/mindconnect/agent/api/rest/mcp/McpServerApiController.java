package ai.mindconnect.agent.api.rest.mcp;

import ai.mindconnect.agent.api.service.ApiList;
import ai.mindconnect.agent.api.service.mcp.McpCatalogEntryView;
import ai.mindconnect.agent.api.service.mcp.McpProbeView;
import ai.mindconnect.agent.api.service.mcp.McpServerApiService;
import ai.mindconnect.agent.api.service.mcp.McpServerView;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.mcp.gateway.domain.McpDiscovery;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** External REST API for the MCP servers of the caller's namespace: what {@link McpServerApiService} does, as JSON. */
@Tag(name = "MCP servers", description = "The MCP servers whose tools the namespace's agents can use.")
@RestController
@RequestMapping("/api/mcp-servers")
public class McpServerApiController {

    private static final String REFUSALS = " Refused with 400 (invalid) for a server that is not well formed or a "
            + "tool name prefix other than the stored one, 403 (forbidden) when the caller may not manage MCP "
            + "servers, 404 (not_found) for a server there is none of and 503 (not_configured) where the "
            + "application runs no MCP gateway; the body is {error, code}.";

    private final McpServerApiService mcpServerApiService;

    public McpServerApiController(ManagementRuntime runtime) {
        this.mcpServerApiService = new McpServerApiService(runtime);
    }

    @Operation(summary = "List the MCP servers",
            description = "Each with its `target`: `type` docker, process or http and what that type needs. The "
                    + "values of `env` and `headers` are answered as ***. `toolCount` is how many tools the gateway "
                    + "offers of the server now.")
    @GetMapping
    public ApiList<McpServerView> getServers() {
        return ApiList.of(mcpServerApiService.getServers());
    }

    @Operation(summary = "Search the catalog",
            description = "Servers a public catalog lists, matching `q`; each with the `target` to register it "
                    + "with, the `requiredEnv` values to fill in and a `suggestedToolNamePrefix`. 503 (not_configured) without a catalog.")
    @GetMapping("/catalog")
    public ApiList<McpCatalogEntryView> searchCatalog(@RequestParam(required = false) String q) {
        return ApiList.of(mcpServerApiService.searchCatalog(q));
    }

    @Operation(summary = "Get an MCP server")
    @GetMapping("/{id}")
    public McpServerView getServer(@PathVariable String id) {
        return mcpServerApiService.getServer(id);
    }

    @Operation(summary = "Register or replace an MCP server",
            description = "Body {displayName?, description?, enabled?, toolNamePrefix, target}. `toolNamePrefix` "
                    + "is needed for a new server and fixed from then on. A value of `env` or `headers` sent as "
                    + "*** keeps the stored one. Answers the server as stored." + REFUSALS)
    @PutMapping("/{id}")
    public McpServerView save(@PathVariable String id, @RequestBody McpServerView server) {
        return mcpServerApiService.save(id, server);
    }

    @Operation(summary = "Remove an MCP server", description = REFUSALS)
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable String id) {
        mcpServerApiService.delete(id);
        return ResponseEntity.noContent().build();
    }

    @Operation(summary = "Probe an MCP server",
            description = "Connects to the server as the body describes it, the body of a registration, and "
                    + "stores nothing. Answers {ok, message, tools, durationMillis}; a server that does not "
                    + "answer is an answer with `ok` false." + REFUSALS)
    @PostMapping("/{id}/probe")
    public McpProbeView probe(@PathVariable String id, @RequestBody McpServerView server) {
        return mcpServerApiService.probe(id, server);
    }

    @Operation(summary = "List an MCP server's tools",
            description = "The tools the server offered when it was last asked: {fetchedAt, tools}, `fetchedAt` "
                    + "null when it never was.")
    @GetMapping("/{id}/tools")
    public McpDiscovery getTools(@PathVariable String id) {
        return mcpServerApiService.getTools(id);
    }

    @Operation(summary = "Ask an MCP server for its tools anew", description = REFUSALS)
    @PostMapping("/{id}/tools/refresh")
    public McpDiscovery refreshTools(@PathVariable String id) {
        return mcpServerApiService.refreshTools(id);
    }
}
