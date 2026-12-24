package ai.mindconnect.agent.api.rest.memory;

import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.api.service.ApiList;
import ai.mindconnect.agent.api.service.auth.RequestRefusedException;
import ai.mindconnect.agent.api.service.memory.UserMemoryApiService;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.tools.usermemory.MemoryEntry;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * External REST API for what agents remember about the users of a namespace: what {@link UserMemoryApiService}
 * does, as JSON. The caller's own memory alone is at {@code /api/memories}.
 */
@Tag(name = "User memories", description = "What agents remember about the users of the namespace, for who "
        + "oversees it.")
@RestController
@RequestMapping("/api/user-memories")
public class UserMemoryApiController {

    private final UserMemoryApiService userMemoryApiService;

    public UserMemoryApiController(ManagementRuntime runtime) {
        this.userMemoryApiService = new UserMemoryApiService(runtime);
    }

    @Operation(summary = "List the memory entries of the namespace's users",
            description = "Every user's entries for who may read every user's sessions, the caller's own for "
                    + "anybody else. `user` narrows to the users whose id contains it, `agentId` to one agent's "
                    + "own entries, `agentId=shared` to the memory all of a user's agents share. 503 "
                    + "(not_configured) where the application keeps no memory.")
    @GetMapping
    public ApiList<MemoryEntry> getEntries(@RequestParam(required = false) String user,
                                           @RequestParam(required = false) String agentId) {
        return ApiList.of(userMemoryApiService.getEntries(user, agentId));
    }

    @Operation(summary = "Get a user's memory entry",
            description = "By name, in the shared memory or, with `agentId`, in that agent's own. 404 "
                    + "(not_found) when there is none, or none the caller may see.")
    @GetMapping("/{userId}/{name}")
    public MemoryEntry getEntry(@PathVariable String userId, @PathVariable String name,
                                @RequestParam(required = false) String agentId) {
        return userMemoryApiService.findEntry(UserId.of(userId), agentOf(agentId), name)
                .orElseThrow(() -> noSuchEntry(name));
    }

    @Operation(summary = "Delete a user's memory entry",
            description = "The user's agents no longer know it from their next round on. 404 (not_found) when "
                    + "there is none, or none the caller may see.")
    @DeleteMapping("/{userId}/{name}")
    public ResponseEntity<Void> delete(@PathVariable String userId, @PathVariable String name,
                                       @RequestParam(required = false) String agentId) {
        if (!userMemoryApiService.delete(UserId.of(userId), agentOf(agentId), name)) {
            throw noSuchEntry(name);
        }
        return ResponseEntity.noContent().build();
    }

    private static AgentId agentOf(String agentId) {
        return agentId == null || agentId.isBlank() || UserMemoryApiService.SHARED.equals(agentId.strip()) ? null
                : AgentId.of(agentId.strip());
    }

    private static RequestRefusedException noSuchEntry(String name) {
        return new RequestRefusedException(RequestRefusedException.Reason.NOT_FOUND,
                "There is no memory entry '" + name + "'");
    }
}
