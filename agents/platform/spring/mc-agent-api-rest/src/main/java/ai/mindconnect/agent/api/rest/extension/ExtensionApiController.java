package ai.mindconnect.agent.api.rest.extension;

import ai.mindconnect.agent.api.service.ApiList;
import ai.mindconnect.agent.api.service.extension.ExtensionApiService;
import ai.mindconnect.agent.api.service.extension.ExtensionView;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** External REST API for the extensions of the caller's namespace: what {@link ExtensionApiService} does, as JSON. */
@Tag(name = "Extensions", description = "The installation's extensions, switched on and off per namespace or brand.")
@RestController
@RequestMapping("/api/extensions")
public class ExtensionApiController {

    private static final String REFUSALS = " Answers the extension as it stands now. Refused with 400 (invalid) "
            + "where the operator or a locked brand has decided, 403 (forbidden) when the caller may not decide "
            + "and 404 (not_found) for an extension there is none of; the body is {error, code}.";

    /** What {@code PUT …/activation} takes. */
    public record ActivationBody(boolean enabled) {
    }

    /** What {@code PUT …/brand-activation} takes: {@code locked} keeps the brand's namespaces from deciding otherwise. */
    public record BrandActivationBody(boolean enabled, boolean locked) {
    }

    private final ExtensionApiService extensionApiService;

    public ExtensionApiController(ManagementRuntime runtime) {
        this.extensionApiService = new ExtensionApiService(runtime);
    }

    @Operation(summary = "List the extensions",
            description = "Each {id, name, version, description, vendor, enabledByDefault, enabled, origin, "
                    + "canDecideHere, brand}: `origin` says whose decision `enabled` is (operator, brand_locked, "
                    + "namespace, brand or default).")
    @GetMapping
    public ApiList<ExtensionView> getExtensions() {
        return ApiList.of(extensionApiService.getExtensions());
    }

    @Operation(summary = "Get an extension")
    @GetMapping("/{id}")
    public ExtensionView getExtension(@PathVariable String id) {
        return extensionApiService.getExtension(id);
    }

    @Operation(summary = "Switch an extension on or off in the caller's namespace",
            description = "Body {enabled}." + REFUSALS)
    @PutMapping("/{id}/activation")
    public ExtensionView decide(@PathVariable String id, @RequestBody ActivationBody body) {
        return extensionApiService.decide(id, body.enabled());
    }

    @Operation(summary = "Take the namespace's decision about an extension back",
            description = "The extension follows its brand, or its default." + REFUSALS)
    @DeleteMapping("/{id}/activation")
    public ExtensionView reset(@PathVariable String id) {
        return extensionApiService.reset(id);
    }

    @Operation(summary = "Switch an extension on or off for the brand",
            description = "Body {enabled, locked}; `locked` keeps the brand's namespaces from deciding "
                    + "otherwise." + REFUSALS)
    @PutMapping("/{id}/brand-activation")
    public ExtensionView decideForBrand(@PathVariable String id, @RequestBody BrandActivationBody body) {
        return extensionApiService.decideForBrand(id, body.enabled(), body.locked());
    }

    @Operation(summary = "Take the brand's decision about an extension back", description = REFUSALS)
    @DeleteMapping("/{id}/brand-activation")
    public ExtensionView resetBrand(@PathVariable String id) {
        return extensionApiService.resetBrand(id);
    }
}
