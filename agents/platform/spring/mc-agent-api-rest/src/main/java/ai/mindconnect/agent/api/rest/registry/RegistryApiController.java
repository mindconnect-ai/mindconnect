package ai.mindconnect.agent.api.rest.registry;

import ai.mindconnect.agent.api.service.ApiList;
import ai.mindconnect.agent.api.service.registry.RegistryApiService;
import ai.mindconnect.agent.api.service.registry.RegistryEntryView;
import ai.mindconnect.agent.api.service.registry.RegistrySourceView;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.registry.domain.ImportReport;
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
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** External REST API for the registries of the caller's namespace: what {@link RegistryApiService} does, as JSON. */
@Tag(name = "Registries", description = "The repositories agents, skills, workflows and LLM configs are installed from.")
@RestController
@RequestMapping("/api/registries")
public class RegistryApiController {

    private static final String REFUSALS = " Refused with 400 (invalid) for a source that is not well formed, 403 "
            + "(forbidden) when the caller may not manage registries, 404 (not_found) for a registry or entry "
            + "there is none of and 503 (not_configured) where the application has no registry; the body is "
            + "{error, code}.";

    private static final String REPORT = " Answers the report {sourceId, entryId, items}, each item {entryId, type, "
            + "name, status, detail} with `status` imported, updated, removed, skipped or failed; an item that "
            + "failed is in the report, not a refusal.";

    private final RegistryApiService registryApiService;

    public RegistryApiController(ManagementRuntime runtime) {
        this.registryApiService = new RegistryApiService(runtime);
    }

    @Operation(summary = "List the registries",
            description = "Each {id, name, owner, repo, ref, indexPath, tokenEnvVar, baseUrl, enabled}; "
                    + "`tokenEnvVar` names the variable a token is read from, never the token.")
    @GetMapping
    public ApiList<RegistrySourceView> getSources() {
        return ApiList.of(registryApiService.getSources());
    }

    @Operation(summary = "Get a registry")
    @GetMapping("/{id}")
    public RegistrySourceView getSource(@PathVariable String id) {
        return registryApiService.getSource(id);
    }

    @Operation(summary = "Add or replace a registry",
            description = "Body {name?, owner, repo, ref?, indexPath?, tokenEnvVar?, baseUrl?, enabled?}; `ref` is "
                    + "main and `indexPath` registry.json when left out." + REFUSALS)
    @PutMapping("/{id}")
    public RegistrySourceView save(@PathVariable String id, @RequestBody RegistrySourceView source) {
        return registryApiService.save(id, source);
    }

    @Operation(summary = "Remove a registry", description = "What was installed from it stays." + REFUSALS)
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable String id) {
        registryApiService.delete(id);
        return ResponseEntity.noContent().build();
    }

    @Operation(summary = "Read a registry's index anew", description = REFUSALS)
    @PostMapping("/{id}/refresh")
    public ResponseEntity<Void> refresh(@PathVariable String id) {
        registryApiService.refresh(id);
        return ResponseEntity.noContent().build();
    }

    @Operation(summary = "List what a registry offers",
            description = "Matching `q` and of `type` (llm-config, agent, workflow, skill, package) when given. "
                    + "Each {entry, installable, present}: `installable` whether this installation can install "
                    + "its kind, `present` whether it is there already.")
    @GetMapping("/{id}/entries")
    public ApiList<RegistryEntryView> getEntries(@PathVariable String id, @RequestParam(required = false) String q,
                                                 @RequestParam(required = false) String type) {
        return ApiList.of(registryApiService.getEntries(id, q, type));
    }

    @Operation(summary = "Install an entry of a registry",
            description = "A package with everything in it. What is there already is left as it is, or "
                    + "replaced with `overwrite=true`." + REPORT + REFUSALS)
    @PostMapping("/{id}/entries/{entryId}/install")
    public ImportReport install(@PathVariable String id, @PathVariable String entryId,
                                @RequestParam(defaultValue = "false") boolean overwrite) {
        return registryApiService.install(id, entryId, overwrite);
    }

    @Operation(summary = "Remove what an entry of a registry installed",
            description = "A package with everything in it." + REPORT + REFUSALS)
    @DeleteMapping("/{id}/entries/{entryId}")
    public ImportReport remove(@PathVariable String id, @PathVariable String entryId) {
        return registryApiService.remove(id, entryId);
    }
}
