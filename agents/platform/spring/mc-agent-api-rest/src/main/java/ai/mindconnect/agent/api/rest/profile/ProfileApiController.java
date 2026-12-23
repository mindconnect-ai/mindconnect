package ai.mindconnect.agent.api.rest.profile;

import ai.mindconnect.agent.api.service.ApiList;
import ai.mindconnect.agent.api.service.profile.ProfileApiService;
import ai.mindconnect.agent.api.service.profile.ProfileView;
import ai.mindconnect.agent.api.service.profile.VariableView;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** External REST API for the caller's own profile: what {@link ProfileApiService} does, as JSON. */
@Tag(name = "Profile", description = "Who the caller is, their time zone and their variables.")
@RestController
@RequestMapping("/api/me")
public class ProfileApiController {

    private final ProfileApiService profileApiService;

    public ProfileApiController(ManagementRuntime runtime) {
        this.profileApiService = new ProfileApiService(runtime);
    }

    /** The one value a time zone is set by. */
    public record TimeZoneBody(String timeZone) { }

    /** The value a variable gets. */
    public record VariableBody(String value) { }

    @Operation(summary = "Who am I",
            description = "The caller: `userId`, `displayName` and `email` as the sign-in told them, the "
                    + "`namespace` of the request and whether the caller manages it, the `timeZone` they chose "
                    + "(null when none) and the `effectiveTimeZone` their agents read times in.")
    @GetMapping
    public ProfileView getProfile() {
        return profileApiService.getProfile();
    }

    @Operation(summary = "Set the caller's time zone",
            description = "Body {timeZone}, an id such as Europe/Zurich; 400 (invalid) for anything else. "
                    + "Answers the profile.")
    @PutMapping("/time-zone")
    public ProfileView setTimeZone(@RequestBody TimeZoneBody body) {
        return profileApiService.setTimeZone(body.timeZone());
    }

    @Operation(summary = "List the caller's variables",
            description = "The names a config may refer to as ${NAME}; a value is never answered.")
    @GetMapping("/variables")
    public ApiList<VariableView> getVariables() {
        return ApiList.of(profileApiService.getVariables());
    }

    @Operation(summary = "Set one of the caller's variables",
            description = "Body {value}; creates the variable or replaces its value. 400 (invalid) for a name "
                    + "that is no variable name or an empty value. Answers the name.")
    @PutMapping("/variables/{name}")
    public VariableView putVariable(@PathVariable String name, @RequestBody VariableBody body) {
        return profileApiService.putVariable(name, body.value());
    }

    @Operation(summary = "Remove one of the caller's variables",
            description = "A config that refers to it falls back to the namespace's or the server's value; 404 "
                    + "(not_found) when the caller has no such variable.")
    @DeleteMapping("/variables/{name}")
    public ResponseEntity<Void> removeVariable(@PathVariable String name) {
        profileApiService.removeVariable(name);
        return ResponseEntity.noContent().build();
    }
}
