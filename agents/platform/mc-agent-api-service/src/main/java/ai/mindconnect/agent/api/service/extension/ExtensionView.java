package ai.mindconnect.agent.api.service.extension;

import ai.mindconnect.extension.domain.ExtensionManifest;
import ai.mindconnect.extension.port.in.ExtensionService;

/**
 * An extension and where it stands in the caller's namespace: whether it is {@code enabled}, by whose decision
 * ({@code origin}: the operator, the brand, the namespace or its own default) and whether the namespace may
 * decide ({@code canDecideHere}). {@code brand} names the brand the namespace belongs to, if any.
 */
public record ExtensionView(String id, String name, String version, String description, String vendor,
                            boolean enabledByDefault, boolean enabled, ExtensionService.Origin origin,
                            boolean canDecideHere, String brand) {

    static ExtensionView of(ExtensionService.Status status) {
        ExtensionManifest manifest = status.manifest();
        return new ExtensionView(status.id().value(), manifest.name(), manifest.version(), manifest.description(),
                manifest.vendor().name() != null ? manifest.vendor().name() : manifest.vendor().id(),
                manifest.isEnabledByDefault(), status.enabled(), status.origin(), status.canDecideHere(),
                status.brand().orElse(null));
    }
}
