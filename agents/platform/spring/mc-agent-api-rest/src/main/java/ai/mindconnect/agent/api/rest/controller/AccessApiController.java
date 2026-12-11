package ai.mindconnect.agent.api.rest.controller;

import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessDeniedException;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.management.port.in.AccessManagement;
import ai.mindconnect.agent.management.port.in.ScopedManagement;
import ai.mindconnect.namespace.domain.AccessGrant;
import ai.mindconnect.namespace.domain.Email;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

/**
 * The groups of the request's namespace and the grants on its definitions, as
 * {@link AccessManagement} keeps them: for the namespace's managers and the installation's admins
 * alone (403 for anyone else).
 */
@Tag(name = "Access", description = "Groups of the namespace, and who may use which agent, tool, MCP server, "
        + "vector store, skill, LLM config or workflow. A definition without grants is open to every member; one with grants is for "
        + "the groups (group:<name>) and people (user:<email>) they name and the namespace's managers. "
        + "Managers only (403).")
@RestController
@RequestMapping("/api/access")
public class AccessApiController {

    /** The members of a group, by e-mail. */
    public record GroupRequest(Set<String> members) {}

    /** Who may, as {@code group:<name>} and {@code user:<email>}, and what; {@code USE} when left out. */
    public record GrantRequest(Set<String> grantees, AccessAction action) {}

    private final ScopedManagement management;

    public AccessApiController(ScopedManagement management) {
        this.management = management;
    }

    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<String> denied(AccessDeniedException e) {
        return ResponseEntity.status(HttpStatus.FORBIDDEN).body(e.getMessage());
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<String> refused(IllegalArgumentException e) {
        return ResponseEntity.badRequest().body(e.getMessage());
    }

    @Operation(summary = "List the groups", description = "Each group of the namespace with its members' addresses.")
    @GetMapping("/groups")
    public Map<String, Set<String>> groups() {
        Map<String, Set<String>> groups = new LinkedHashMap<>();
        access().getGroups().forEach((group, members) -> groups.put(group,
                members.stream().map(Email::value).collect(Collectors.toCollection(TreeSet::new))));
        return groups;
    }

    @Operation(summary = "Set a group's members", description = "Makes the group, or replaces its members.")
    @PutMapping("/groups/{group}")
    public ResponseEntity<Void> setGroupMembers(@PathVariable String group, @RequestBody GroupRequest request) {
        Set<String> members = request.members() == null ? Set.of() : request.members();
        access().setGroupMembers(group, members.stream().map(Email::of).collect(Collectors.toSet()));
        return ResponseEntity.noContent().build();
    }

    @Operation(summary = "Delete a group", description = "The grants that named the group name it no longer.")
    @DeleteMapping("/groups/{group}")
    public ResponseEntity<Void> deleteGroup(@PathVariable String group) {
        access().deleteGroup(group);
        return ResponseEntity.noContent().build();
    }

    @Operation(summary = "List the grants on a definition",
            description = "kind is agents, tools, mcp-servers, vector-stores, skills, llm-configs or workflows (by "
                    + "id); the grants on the name and on every pattern (bank_*) that matches it. Empty: open to "
                    + "every member. An LLM config's grant restricts choosing it as a model, not a stored agent's "
                    + "own; a workflow's restricts its chat tool workflow_<id>.")
    @GetMapping("/grants/{kind}/{name}")
    public List<AccessGrant> grants(@PathVariable String kind, @PathVariable String name) {
        return access().getGrants(resource(kind, name));
    }

    @Operation(summary = "Restrict a definition",
            description = "Only the groups and people named — and the managers — may use and see it. A name with * "
                    + "stands for every definition of the kind it matches.")
    @PutMapping("/grants/{kind}/{name}")
    public ResponseEntity<Void> setGrants(@PathVariable String kind, @PathVariable String name,
                                          @RequestBody GrantRequest request) {
        access().setGrants(resource(kind, name), request.grantees() == null ? Set.of() : request.grantees(),
                request.action() == null ? AccessAction.USE : request.action());
        return ResponseEntity.noContent().build();
    }

    @Operation(summary = "Open a definition", description = "Takes the grants on the name away: every member may again.")
    @DeleteMapping("/grants/{kind}/{name}")
    public ResponseEntity<Void> clearGrants(@PathVariable String kind, @PathVariable String name) {
        access().clearGrants(resource(kind, name));
        return ResponseEntity.noContent().build();
    }

    private AccessManagement access() {
        return management.accessManagement();
    }

    private static AccessResource resource(String kind, String name) {
        return switch (kind) {
            case "agents" -> AccessResource.Agent.of(name);
            case "tools" -> AccessResource.Tool.of(name);
            case "mcp-servers" -> AccessResource.McpServer.of(name);
            case "vector-stores" -> AccessResource.VectorStore.of(name);
            case "skills" -> AccessResource.Skill.of(name);
            case "llm-configs" -> AccessResource.LlmConfig.of(name);
            case "workflows" -> AccessResource.Workflow.of(name);
            default -> throw new IllegalArgumentException("No kind of definition '" + kind
                    + "': agents, tools, mcp-servers, vector-stores, skills, llm-configs or workflows");
        };
    }
}
