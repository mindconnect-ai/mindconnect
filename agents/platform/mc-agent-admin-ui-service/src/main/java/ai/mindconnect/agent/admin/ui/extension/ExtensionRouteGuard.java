package ai.mindconnect.agent.admin.ui.extension;

import java.util.Objects;
import java.util.Optional;

import ai.mindconnect.extension.port.in.ExtensionService;

/**
 * Admin UI namespaces: says why a route is not there — it belongs to an extension switched off in the current
 * namespace, or to an extension where no namespace is bound to ask. A path no extension owns it leaves alone.
 */
public final class ExtensionRouteGuard {

    private final ExtensionService extensionService;

    public ExtensionRouteGuard(ExtensionService extensionService) {
        this.extensionService = Objects.requireNonNull(extensionService, "extensionService");
    }

    /** Why {@code path} answers 404 here; empty when it is served. */
    public Optional<String> notFound(String path) {
        Optional<ExtensionService.Status> owner;
        try {
            owner = extensionService.routeOwner(path);
        } catch (IllegalStateException noScope) {
            return Optional.of("No namespace to serve an extension's route in");
        }
        return owner.filter(status -> !status.enabled())
                .map(status -> "'" + status.manifest().name() + "' is switched off in this namespace");
    }

    /** Whether an extension opened {@code path} to the users of the current namespace; false where none is bound. */
    public boolean opensToUsers(String path) {
        try {
            return extensionService.opensToUsers(path);
        } catch (IllegalStateException noScope) {
            return false;
        }
    }
}
