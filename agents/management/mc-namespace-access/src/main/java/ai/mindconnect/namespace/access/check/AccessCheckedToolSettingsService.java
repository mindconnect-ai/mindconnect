package ai.mindconnect.namespace.access.check;

import java.util.Map;

import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessDeniedException;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.port.in.AccessGuard;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.tool.domain.ToolSettings;
import ai.mindconnect.agent.tool.port.in.ToolSettingsService;

/**
 * The namespace's tool settings as whoever the current work runs for may reach them: every user of the namespace
 * reads them, as they read its tools; only whoever may {@link AccessAction#MANAGE manage} the namespace, and the
 * system, changes them. Anyone else is refused with {@link AccessDeniedException}. The access plugin decorates the
 * registry's service with it ({@link SessionAccessCheck}); a turn reads the settings from the store below, unchecked, as
 * it binds the tools for whoever it runs.
 */
final class AccessCheckedToolSettingsService implements ToolSettingsService {

    private final ToolSettingsService toolSettingsService;
    private final AccessGuard guard;
    private final ScopeSupplier scope;

    AccessCheckedToolSettingsService(ToolSettingsService toolSettingsService, AccessGuard guard,
                                     ScopeSupplier scope) {
        this.toolSettingsService = toolSettingsService;
        this.guard = guard;
        this.scope = scope;
    }

    @Override
    public ToolSettings getToolSettings(String toolName) {
        require(AccessAction.READ);
        return toolSettingsService.getToolSettings(toolName);
    }

    @Override
    public Map<String, ToolSettings> getAllToolSettings() {
        require(AccessAction.READ);
        return toolSettingsService.getAllToolSettings();
    }

    @Override
    public void updateToolSettings(String toolName, ToolSettings settings) {
        require(AccessAction.MANAGE);
        toolSettingsService.updateToolSettings(toolName, settings);
    }

    private void require(AccessAction action) {
        guard.require(action, AccessResource.Namespace.of(scope.namespace().value()));
    }
}
