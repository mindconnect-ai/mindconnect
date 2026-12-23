package ai.mindconnect.agent.api.rest.namespace;

import ai.mindconnect.agent.api.rest.profile.ProfileApiController;
import ai.mindconnect.agent.api.service.ApiList;
import ai.mindconnect.agent.api.service.namespace.NamespaceApiService;
import ai.mindconnect.agent.api.service.namespace.NamespaceView;
import ai.mindconnect.agent.api.service.namespace.NewNamespace;
import ai.mindconnect.agent.api.service.profile.VariableView;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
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
import org.springframework.web.bind.annotation.RestController;

/** External REST API for the namespaces a caller works in: what {@link NamespaceApiService} does, as JSON. */
@Tag(name = "Namespaces", description = "The namespaces a user works in. Members, groups and grants of one are "
        + "under /api/access.")
@RestController
@RequestMapping("/api/namespaces")
public class NamespaceApiController {

    private static final String REFUSALS = " Refused with 400 (invalid) where the namespace's rules say no, 403 "
            + "(forbidden) for what only an admin of it may do and 404 (not_found) for a namespace the caller is "
            + "not in; the body is {error, code}.";

    private final NamespaceApiService namespaceApiService;

    public NamespaceApiController(ManagementRuntime runtime) {
        this.namespaceApiService = new NamespaceApiService(runtime);
    }

    @Operation(summary = "List the caller's namespaces",
            description = "Each with the caller's `role` (creator, admin, user, or everyone for the open default "
                    + "namespace), its `members` count, whether this request works in it (`current`) and whether "
                    + "it is the one a request works in that names none (`selected`).")
    @GetMapping
    public ApiList<NamespaceView> getNamespaces() {
        return ApiList.of(namespaceApiService.getNamespaces());
    }

    @Operation(summary = "Get one of the caller's namespaces")
    @GetMapping("/{id}")
    public NamespaceView getNamespace(@PathVariable String id) {
        return namespaceApiService.getNamespace(id);
    }

    @Operation(summary = "Create a namespace",
            description = "Body {id, displayName?}; the id is for good: lower-case letters, digits, '-' and '_'. "
                    + "The caller becomes its creator. 403 (forbidden) where the installation does not let the "
                    + "caller create namespaces, 400 (invalid) for an id that is taken, reserved or malformed.")
    @PostMapping
    public NamespaceView create(@RequestBody NewNamespace wanted) {
        return namespaceApiService.create(wanted);
    }

    @Operation(summary = "Select a namespace",
            description = "Makes it the namespace the caller's requests work in when they name none." + REFUSALS)
    @PostMapping("/{id}/select")
    public NamespaceView select(@PathVariable String id) {
        return namespaceApiService.select(id);
    }

    @Operation(summary = "Leave a namespace",
            description = "The caller is no longer a member and needs a new invitation to come back." + REFUSALS)
    @PostMapping("/{id}/leave")
    public ResponseEntity<Void> leave(@PathVariable String id) {
        namespaceApiService.leave(id);
        return ResponseEntity.noContent().build();
    }

    @Operation(summary = "Delete a namespace",
            description = "Removes the namespace with everything in it: agents, sessions, files, workflows, "
                    + "vector stores, MCP servers. This cannot be undone. Only its creator may, and the default "
                    + "namespace stays: 400 (invalid) otherwise; 500 (failed) when a store could not remove its "
                    + "data, and the namespace is then still there." + REFUSALS)
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable String id) {
        namespaceApiService.delete(id);
        return ResponseEntity.noContent().build();
    }

    @Operation(summary = "List a namespace's variables",
            description = "The names a config in the namespace may refer to as ${NAME}, for its admins; a value "
                    + "is never answered." + REFUSALS)
    @GetMapping("/{id}/variables")
    public ApiList<VariableView> getVariables(@PathVariable String id) {
        return ApiList.of(namespaceApiService.getVariables(id));
    }

    @Operation(summary = "Set a variable of a namespace", description = "Body {value}." + REFUSALS)
    @PutMapping("/{id}/variables/{name}")
    public VariableView putVariable(@PathVariable String id, @PathVariable String name,
                                    @RequestBody ProfileApiController.VariableBody body) {
        return namespaceApiService.putVariable(id, name, body.value());
    }

    @Operation(summary = "Remove a variable of a namespace", description = REFUSALS)
    @DeleteMapping("/{id}/variables/{name}")
    public ResponseEntity<Void> removeVariable(@PathVariable String id, @PathVariable String name) {
        namespaceApiService.removeVariable(id, name);
        return ResponseEntity.noContent().build();
    }
}
