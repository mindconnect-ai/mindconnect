package ai.mindconnect.agent.api.service.extension;

import java.util.List;

import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.api.service.NotConfiguredException;
import ai.mindconnect.agent.api.service.auth.RequestRefusedException;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.extension.domain.ExtensionId;
import ai.mindconnect.extension.port.in.ExtensionService;

/**
 * The extensions of the installation as the caller's namespace sees them, switched on and off there or for the
 * namespace's brand, by who manages the namespace: the extension service asks nobody who calls. What a decision of
 * the operator or a locked brand rules out is the caller's mistake, not a fault.
 */
public final class ExtensionApiService {

    private final ManagementRuntime runtime;

    public ExtensionApiService(ManagementRuntime runtime) {
        this.runtime = runtime;
    }

    public List<ExtensionView> getExtensions() {
        return extensionService().list().stream().map(ExtensionView::of).toList();
    }

    public ExtensionView getExtension(String id) {
        return extensionService().find(ExtensionId.of(id)).map(ExtensionView::of).orElseThrow(() ->
                new RequestRefusedException(RequestRefusedException.Reason.NOT_FOUND, "No such extension: " + id));
    }

    /** Switches the extension on or off in the caller's namespace. */
    public ExtensionView decide(String id, boolean enabled) {
        ExtensionId extensionId = known(id);
        deciding(() -> {
            if (enabled) {
                extensionService().enable(extensionId, runtime.scope().user());
            } else {
                extensionService().disable(extensionId, runtime.scope().user());
            }
        });
        return getExtension(id);
    }

    /** Takes the namespace's decision back: the extension follows its brand, or its default. */
    public ExtensionView reset(String id) {
        ExtensionId extensionId = known(id);
        deciding(() -> extensionService().reset(extensionId));
        return getExtension(id);
    }

    /** Switches the extension on or off for the brand; {@code locked} keeps its namespaces from deciding otherwise. */
    public ExtensionView decideForBrand(String id, boolean enabled, boolean locked) {
        ExtensionId extensionId = known(id);
        deciding(() -> extensionService().decideForBrand(extensionId, enabled, locked, runtime.scope().user()));
        return getExtension(id);
    }

    public ExtensionView resetBrand(String id) {
        ExtensionId extensionId = known(id);
        deciding(() -> extensionService().resetBrand(extensionId));
        return getExtension(id);
    }

    private ExtensionId known(String id) {
        return ExtensionId.of(getExtension(id).id());
    }

    private static void deciding(Runnable decision) {
        try {
            decision.run();
        } catch (IllegalStateException | UnsupportedOperationException ruledOut) {
            throw new IllegalArgumentException(ruledOut.getMessage(), ruledOut);
        }
    }

    private ExtensionService extensionService() {
        runtime.accessGuard().require(AccessAction.MANAGE,
                AccessResource.Namespace.of(runtime.scope().namespace().value()));
        return runtime.find(ExtensionService.class).orElseThrow(() -> new NotConfiguredException("Extensions"));
    }
}
