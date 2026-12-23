package ai.mindconnect.agent.api.rest.apitoken;

import ai.mindconnect.agent.api.service.ApiList;
import ai.mindconnect.agent.api.service.apitoken.ApiTokenApiService;
import ai.mindconnect.agent.api.service.apitoken.ApiTokenView;
import ai.mindconnect.agent.api.service.apitoken.IssuedApiToken;
import ai.mindconnect.agent.api.service.apitoken.NewApiToken;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** External REST API for the caller's API tokens: what {@link ApiTokenApiService} does, as JSON. */
@Tag(name = "API tokens", description = "The tokens a program signs in with as the caller.")
@RestController
@RequestMapping("/api/api-tokens")
public class ApiTokenApiController {

    private final ApiTokenApiService apiTokenApiService;

    public ApiTokenApiController(ManagementRuntime runtime) {
        this.apiTokenApiService = new ApiTokenApiService(runtime);
    }

    @Operation(summary = "List the caller's API tokens",
            description = "Each with its `name`, a `hint` of the secret, `createdAt`, `expiresAt` (null: never) "
                    + "and `lastUsedAt`; the secret is not stored and not answered.")
    @GetMapping
    public ApiList<ApiTokenView> getTokens() {
        return ApiList.of(apiTokenApiService.getTokens());
    }

    @Operation(summary = "Make an API token",
            description = "Body {name, expiresAt?}; without `expiresAt` the token never expires. Answers {token, "
                    + "secret}: the `secret` is what a program sends as its bearer token, and it is answered this "
                    + "once. 400 (invalid) for a missing or overlong name.")
    @PostMapping
    public IssuedApiToken issue(@RequestBody NewApiToken wanted) {
        return apiTokenApiService.issue(wanted);
    }

    @Operation(summary = "Revoke an API token",
            description = "Programs using it can no longer sign in; 404 (not_found) for a token that is not the "
                    + "caller's.")
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> revoke(@PathVariable String id) {
        apiTokenApiService.revoke(id);
        return ResponseEntity.noContent().build();
    }
}
