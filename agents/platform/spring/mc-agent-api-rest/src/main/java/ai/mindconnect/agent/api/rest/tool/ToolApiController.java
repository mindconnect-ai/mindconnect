package ai.mindconnect.agent.api.rest.tool;

import java.util.Map;

import ai.mindconnect.agent.api.service.ApiList;
import ai.mindconnect.agent.api.service.tool.ToolApiService;
import ai.mindconnect.agent.api.service.tool.ToolSettingsView;
import ai.mindconnect.agent.api.service.tool.ToolTestResult;
import ai.mindconnect.agent.api.service.tool.ToolView;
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

/** External REST API for the tool catalog of the caller's namespace: what {@link ToolApiService} does, as JSON. */
@Tag(name = "Tools", description = "Every tool the runtime can provide, what the namespace changed about it, "
        + "and a test call.")
@RestController
@RequestMapping("/api/tools")
public class ToolApiController {

    private static final String REFUSALS = " Refused with 403 (forbidden) when the caller may not manage the "
            + "namespace, 404 (not_found) for a tool the catalog does not hold and 503 (not_configured) where the "
            + "application stores no tool settings; the body is {error, code}.";

    private final ToolApiService toolApiService;

    public ToolApiController(ManagementRuntime runtime) {
        this.toolApiService = new ToolApiService(runtime);
    }

    @Operation(summary = "List the tools",
            description = "The catalog, ordered by group, subgroup and name. `enabled` is false for a tool the "
                    + "namespace switched off, `unavailableBecause` says why a tool cannot run here, "
                    + "`connectionProvider` names the service whose account it needs. `parametersSchema` is what a "
                    + "model is told, `overridesSchema` what a binding of an agent may set.")
    @GetMapping
    public ApiList<ToolView> getTools() {
        return ApiList.of(toolApiService.getTools());
    }

    @Operation(summary = "Get a tool", description = "One tool of the catalog; 404 (not_found) when there is none.")
    @GetMapping("/{name}")
    public ToolView getTool(@PathVariable String name) {
        return toolApiService.getTool(name);
    }

    @Operation(summary = "Get a tool's settings",
            description = "What the namespace changed about the tool; every field is null while nothing deviates.")
    @GetMapping("/{name}/settings")
    public ToolSettingsView getSettings(@PathVariable String name) {
        return toolApiService.getSettings(name);
    }

    @Operation(summary = "Replace a tool's settings",
            description = "`enabled` false switches the tool off for the namespace, `description` and "
                    + "`parameterDescriptions` replace what a model is told, `usersMayAdd` decides whether users may "
                    + "add the tool to their own chats; a field left out or null goes back to the tool's default. "
                    + "Answers the settings as stored." + REFUSALS)
    @PutMapping("/{name}/settings")
    public ToolSettingsView updateSettings(@PathVariable String name, @RequestBody ToolSettingsView settingsView) {
        return toolApiService.updateSettings(name, settingsView);
    }

    @Operation(summary = "Reset a tool's settings", description = "The tool describes itself again." + REFUSALS)
    @DeleteMapping("/{name}/settings")
    public ResponseEntity<Void> resetSettings(@PathVariable String name) {
        toolApiService.resetSettings(name);
        return ResponseEntity.noContent().build();
    }

    @Operation(summary = "Test a tool",
            description = "Runs the tool once as the caller, outside of any chat, with the JSON object of the body "
                    + "as its arguments. The tool runs for real: what it sends is sent. Answers {ok, text, error, "
                    + "durationMillis}; a failure of the tool is an answer with `ok` false, not an error." + REFUSALS)
    @PostMapping("/{name}/test")
    public ToolTestResult test(@PathVariable String name, @RequestBody(required = false) Map<String, Object> arguments) {
        return toolApiService.test(name, arguments);
    }
}
