package ai.mindconnect.agent.api.service.initialdata;

import java.util.List;

import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.api.service.NotConfiguredException;
import ai.mindconnect.agent.api.service.auth.RequestRefusedException;
import ai.mindconnect.agent.management.initialdata.InitialDataUpdateService;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;

/**
 * What this version ships differently from what the caller's namespace holds, reviewed and taken over a record
 * or a field at a time, by who manages the namespace: the update service compares and writes past the stores'
 * own access checks.
 */
public final class InitialDataUpdateApiService {

    private final ManagementRuntime runtime;

    public InitialDataUpdateApiService(ManagementRuntime runtime) {
        this.runtime = runtime;
    }

    public List<InitialDataUpdateView> getUpdates() {
        return updateService().pending().stream().map(InitialDataUpdateView::of).toList();
    }

    /** Saves the shipped record over the stored one. */
    public void apply(String updateId) {
        InitialDataUpdateService updateService = updateService();
        pending(updateService, updateId);
        updateService.apply(updateId);
    }

    /** Takes over one field of the shipped record and leaves the rest of the stored one. */
    public void applyField(String updateId, String field) {
        InitialDataUpdateService updateService = updateService();
        if (pending(updateService, updateId).diffs().stream().noneMatch(diff -> diff.field().equals(field))) {
            throw new RequestRefusedException(RequestRefusedException.Reason.NOT_FOUND,
                    "The update " + updateId + " does not differ in " + field);
        }
        updateService.applyField(updateId, field);
    }

    /** Applies every pending update, and answers how many there were. */
    public int applyAll() {
        return updateService().applyAll();
    }

    private static InitialDataUpdateView pending(InitialDataUpdateService updateService, String updateId) {
        return updateService.pending().stream().map(InitialDataUpdateView::of)
                .filter(update -> update.id().equals(updateId)).findFirst()
                .orElseThrow(() -> new RequestRefusedException(RequestRefusedException.Reason.NOT_FOUND,
                        "No such pending update: " + updateId));
    }

    private InitialDataUpdateService updateService() {
        runtime.accessGuard().require(AccessAction.MANAGE,
                AccessResource.Namespace.of(runtime.scope().namespace().value()));
        return runtime.find(InitialDataUpdateService.class)
                .orElseThrow(() -> new NotConfiguredException("Initial data updates"));
    }
}
