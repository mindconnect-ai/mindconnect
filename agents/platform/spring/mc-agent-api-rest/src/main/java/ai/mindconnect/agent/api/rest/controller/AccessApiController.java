package ai.mindconnect.agent.api.rest.controller;

import java.util.List;

import ai.mindconnect.agent.api.service.ApiList;
import ai.mindconnect.agent.api.service.access.AccessApiService;
import ai.mindconnect.agent.api.service.access.GrantEdit;
import ai.mindconnect.agent.api.service.access.Group;
import ai.mindconnect.agent.api.service.access.GroupEdit;
import ai.mindconnect.agent.api.service.access.Member;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.namespace.domain.AccessGrant;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * The members and groups of the request's namespace and the grants on its definitions, as {@link AccessApiService} keeps
 * them: for the namespace's managers alone (403 for anyone else). Refusals are answered by {@link ApiErrorAdvice}.
 */
@Tag(name = "Access", description = "Members and groups of the namespace, and who may use which agent, tool, MCP server, "
        + "vector store, skill, LLM config or workflow. A definition without grants is open to every member; one with grants is for "
        + "the groups (group:<name>) and people (user:<email>) they name and the namespace's managers. "
        + "Managers only (403).")
@RestController
@RequestMapping("/api/access")
public class AccessApiController {

    private final AccessApiService access;

    public AccessApiController(ManagementRuntime runtime) {
        this.access = new AccessApiService(runtime);
    }

    @Operation(summary = "List the groups", description = "Each group of the namespace with its members' addresses.")
    @GetMapping("/groups")
    public ApiList<Group> getGroups() {
        return ApiList.of(access.getGroups());
    }

    @Operation(summary = "Read a group", description = "404 for a group the namespace does not have.")
    @GetMapping("/groups/{group}")
    public Group getGroup(@PathVariable String group) {
        return access.getGroup(group);
    }

    @Operation(summary = "Set a group's members", description = "Makes the group, or replaces its members.")
    @PutMapping("/groups/{group}")
    public Group putGroup(@PathVariable String group, @RequestBody GroupEdit edit) {
        return access.putGroup(group, edit);
    }

    @Operation(summary = "Delete a group", description = "The grants that named the group name it no longer; 404 "
            + "for a group the namespace does not have.")
    @DeleteMapping("/groups/{group}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteGroup(@PathVariable String group) {
        access.deleteGroup(group);
    }

    @Operation(summary = "List the members", description = "The namespace's members by e-mail address, each in "
            + "their role (admin or user): its admins, then its users.")
    @GetMapping("/members")
    public ApiList<Member> getMembers() {
        return ApiList.of(access.getMembers());
    }

    @Operation(summary = "Set a member", description = "Invites the address in the body's role — somebody who has "
            + "never signed in included, whose first sign-in finds it — or changes the role of a member: "
            + "{\"role\": \"admin\"}. 400 where the namespace's rules refuse it: the creator stays an admin, the "
            + "open default namespace lists nobody.")
    @PutMapping("/members/{email}")
    public Member putMember(@PathVariable String email, @RequestBody Member edit) {
        return access.putMember(email, edit);
    }

    @Operation(summary = "List the grants on a definition",
            description = "kind is agents, tools, mcp-servers, vector-stores, skills, llm-configs or workflows (by "
                    + "id); the grants on the name and on every pattern (bank_*) that matches it. Empty: open to "
                    + "every member. An LLM config's grant restricts choosing it as a model, not a stored agent's "
                    + "own; a workflow's restricts its chat tool workflow_<id>.")
    @GetMapping("/grants/{kind}/{name}")
    public ApiList<AccessGrant> getGrants(@PathVariable String kind, @PathVariable String name) {
        return ApiList.of(access.getGrants(kind, name));
    }

    @Operation(summary = "Restrict a definition",
            description = "Only the groups and people named — and the managers — may use and see it. A name with * "
                    + "stands for every definition of the kind it matches. Answers the grants that cover it now.")
    @PutMapping("/grants/{kind}/{name}")
    public ApiList<AccessGrant> putGrant(@PathVariable String kind, @PathVariable String name,
                                      @RequestBody GrantEdit edit) {
        return ApiList.of(access.putGrant(kind, name, edit));
    }

    @Operation(summary = "Open a definition", description = "Takes the grants on the name away: every member may "
            + "again. A definition without grants stays as it is.")
    @DeleteMapping("/grants/{kind}/{name}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteGrants(@PathVariable String kind, @PathVariable String name) {
        access.deleteGrants(kind, name);
    }
}
