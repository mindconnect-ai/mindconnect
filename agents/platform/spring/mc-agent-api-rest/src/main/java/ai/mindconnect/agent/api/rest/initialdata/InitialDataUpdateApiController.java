package ai.mindconnect.agent.api.rest.initialdata;

import java.util.Map;

import ai.mindconnect.agent.api.service.ApiList;
import ai.mindconnect.agent.api.service.initialdata.InitialDataUpdateApiService;
import ai.mindconnect.agent.api.service.initialdata.InitialDataUpdateView;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * External REST API for what this version ships differently from what the namespace holds: what
 * {@link InitialDataUpdateApiService} does, as JSON. An update's id holds a colon and a name of any shape, so it
 * travels as a query parameter, not in the path.
 */
@Tag(name = "Initial data updates", description = "Shipped records the namespace lacks or holds differently.")
@RestController
@RequestMapping("/api/initial-data-updates")
public class InitialDataUpdateApiController {

    private static final String REFUSALS = " Refused with 403 (forbidden) for who does not manage the namespace, "
            + "404 (not_found) for an update that is not pending and 503 (not_configured) where the application "
            + "ships no initial data; the body is {error, code}.";

    private final InitialDataUpdateApiService initialDataUpdateApiService;

    public InitialDataUpdateApiController(ManagementRuntime runtime) {
        this.initialDataUpdateApiService = new InitialDataUpdateApiService(runtime);
    }

    @Operation(summary = "List the pending updates",
            description = "Each {id, type, name, status, diffs}: `type` llm-config, agent, skill or workflow, "
                    + "`status` NEW or CHANGED, each diff {field, before, after} as JSON text. A key's value is "
                    + "never in a diff, only whether it differs." + REFUSALS)
    @GetMapping
    public ApiList<InitialDataUpdateView> getUpdates() {
        return ApiList.of(initialDataUpdateApiService.getUpdates());
    }

    @Operation(summary = "Apply a pending update",
            description = "Saves the shipped record over the stored one; with `field`, only that field." + REFUSALS)
    @PostMapping("/apply")
    public ResponseEntity<Void> apply(@RequestParam String id, @RequestParam(required = false) String field) {
        if (field == null) {
            initialDataUpdateApiService.apply(id);
        } else {
            initialDataUpdateApiService.applyField(id, field);
        }
        return ResponseEntity.noContent().build();
    }

    @Operation(summary = "Apply every pending update", description = "Answers {applied}." + REFUSALS)
    @PostMapping("/apply-all")
    public Map<String, Integer> applyAll() {
        return Map.of("applied", initialDataUpdateApiService.applyAll());
    }
}
