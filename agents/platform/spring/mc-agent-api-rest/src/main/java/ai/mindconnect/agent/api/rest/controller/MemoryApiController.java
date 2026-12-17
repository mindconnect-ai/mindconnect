package ai.mindconnect.agent.api.rest.controller;

import java.util.List;
import java.util.NoSuchElementException;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;

import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.api.service.ApiList;
import ai.mindconnect.agent.api.service.NotConfiguredException;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.tools.usermemory.MemoryEntry;
import ai.mindconnect.agent.tools.usermemory.OwnMemoryService;

/**
 * What agents remember about the caller across chats — read and delete, for
 * the caller's own entries only, as the runtime's {@link OwnMemoryService}
 * hands them out. Writing stays with the agents' memory tools.
 * {@code agentId} names an agent's own memory; left out, the call is about the
 * memory every agent of the caller shares.
 */
@Tag(name = "Memory", description = "What agents remember about you across chats: the memory all your "
        + "agents share, and what single agents keep for themselves. Read and delete your own entries; "
        + "agents write them with their memory tools.")
@RestController
@RequestMapping("/api/memories")
public class MemoryApiController {

    private final ManagementRuntime runtime;

    public MemoryApiController(ManagementRuntime runtime) {
        this.runtime = runtime;
    }

    @Operation(summary = "List your memory entries",
            description = "Every entry agents keep about you — the shared memory and each agent's own "
                    + "(`agentId` set) — most recently changed first. `agentId` narrows to one agent's own "
                    + "entries; `agentId=shared` to the shared memory.")
    @GetMapping
    public ApiList<MemoryEntry> list(@Parameter(description = "An agent id, or `shared`")
                                  @RequestParam(value = "agentId", required = false) String agent) {
        List<MemoryEntry> entries = service().getEntries();
        if (agent == null || agent.isBlank()) return ApiList.of(entries);
        AgentId only = agentOf(agent);
        return ApiList.of(entries.stream()
                .filter(e -> only == null ? e.shared() : only.equals(e.agentId()))
                .toList());
    }

    @Operation(summary = "Get one of your memory entries",
            description = "By name, in the shared memory or, with `agentId`, in that agent's own. 404 when "
                    + "there is none.")
    @GetMapping("/{name}")
    public ResponseEntity<MemoryEntry> get(@PathVariable("name") String name,
                                           @Parameter(description = "An agent id; leave out for the shared memory")
                                           @RequestParam(value = "agentId", required = false) String agent) {
        return ResponseEntity.ok(service().findEntry(agentOf(agent), name).orElseThrow(() -> notFound(name)));
    }

    @Operation(summary = "Delete one of your memory entries",
            description = "By name, in the shared memory or, with `agentId`, in that agent's own. The agents "
                    + "no longer know it from their next round on. 404 when there is none.")
    @DeleteMapping("/{name}")
    public ResponseEntity<Void> delete(@PathVariable("name") String name,
                                       @Parameter(description = "An agent id; leave out for the shared memory")
                                       @RequestParam(value = "agentId", required = false) String agent) {
        if (!service().delete(agentOf(agent), name)) throw notFound(name);
        return ResponseEntity.noContent().build();
    }

    /** The runtime's memory; on a runtime without it every call answers 503. */
    private OwnMemoryService service() {
        return runtime.find(OwnMemoryService.class).orElseThrow(() -> new NotConfiguredException("Memory"));
    }

    private static NoSuchElementException notFound(String name) {
        return new NoSuchElementException("There is no memory entry '" + name + "'");
    }

    /** {@code null}, blank and {@code shared} mean the shared memory. */
    private static AgentId agentOf(String agent) {
        if (agent == null || agent.isBlank() || "shared".equalsIgnoreCase(agent.strip())) return null;
        return AgentId.of(agent.strip());
    }
}
