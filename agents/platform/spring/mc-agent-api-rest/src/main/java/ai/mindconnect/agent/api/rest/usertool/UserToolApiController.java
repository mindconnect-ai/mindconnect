package ai.mindconnect.agent.api.rest.usertool;

import ai.mindconnect.agent.api.service.ApiList;
import ai.mindconnect.agent.api.service.usertool.UserToolApiService;
import ai.mindconnect.agent.api.service.usertool.UserToolEdit;
import ai.mindconnect.agent.api.service.usertool.UserToolOffer;
import ai.mindconnect.agent.api.service.usertool.UserToolView;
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

/** External REST API for the tools a caller added to their own chats: what {@link UserToolApiService} does, as JSON. */
@Tag(name = "User tools", description = "The tools a user added to their own chats, beside those an agent brings.")
@RestController
@RequestMapping("/api/user-tools")
public class UserToolApiController {

    private static final String REFUSALS = " Refused with 400 (invalid) for a tool the namespace does not offer or "
            + "a name the caller's tools already hold, 404 (not_found) for a tool that is not the caller's and 503 "
            + "(not_configured) where the application stores no user tools; the body is {error, code}.";

    private final UserToolApiService userToolApiService;

    public UserToolApiController(ManagementRuntime runtime) {
        this.userToolApiService = new UserToolApiService(runtime);
    }

    @Operation(summary = "List what can be added",
            description = "The tools and sets of tools the namespace lets its users add; `toolName` is what a new "
                    + "user tool names it by, `set` is true where it stands for all of `tools`.")
    @GetMapping("/offers")
    public ApiList<UserToolOffer> getOffers() {
        return ApiList.of(userToolApiService.getOffers());
    }

    @Operation(summary = "List the caller's tools")
    @GetMapping
    public ApiList<UserToolView> getUserTools() {
        return ApiList.of(userToolApiService.getUserTools());
    }

    @Operation(summary = "Get one of the caller's tools")
    @GetMapping("/{id}")
    public UserToolView getUserTool(@PathVariable String id) {
        return userToolApiService.getUserTool(id);
    }

    @Operation(summary = "Add a tool",
            description = "Body {toolName, alias?, description?, params?, enabled?, needsApproval?, members?}: "
                    + "`toolName` from the offers, `alias` a second name for the same tool, `params` such as the "
                    + "`account` it uses, `members` per tool of a set {enabled, needsApproval}. The tool is in the "
                    + "caller's chats from the next message on." + REFUSALS)
    @PostMapping
    public UserToolView create(@RequestBody UserToolEdit edit) {
        return userToolApiService.create(edit);
    }

    @Operation(summary = "Replace one of the caller's tools",
            description = "The body of an add without `toolName`; it replaces everything said about the tool, so a "
                    + "field left out is cleared and `enabled` is true unless it says false." + REFUSALS)
    @PutMapping("/{id}")
    public UserToolView update(@PathVariable String id, @RequestBody UserToolEdit edit) {
        return userToolApiService.update(id, edit);
    }

    @Operation(summary = "Remove one of the caller's tools", description = REFUSALS)
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable String id) {
        userToolApiService.delete(id);
        return ResponseEntity.noContent().build();
    }
}
