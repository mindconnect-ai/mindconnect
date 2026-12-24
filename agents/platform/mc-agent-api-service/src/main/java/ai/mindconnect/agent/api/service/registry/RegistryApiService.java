package ai.mindconnect.agent.api.service.registry;

import java.util.Arrays;
import java.util.List;
import java.util.Set;

import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.api.service.NotConfiguredException;
import ai.mindconnect.agent.api.service.auth.RequestRefusedException;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.registry.domain.ImportMode;
import ai.mindconnect.agent.registry.domain.ImportReport;
import ai.mindconnect.agent.registry.domain.RegistryItemType;
import ai.mindconnect.agent.registry.domain.RegistrySource;
import ai.mindconnect.agent.registry.domain.RegistrySourceId;
import ai.mindconnect.agent.registry.port.in.RegistryService;

/**
 * The registries of the caller's namespace: the repositories it installs from, what they offer and installing
 * or removing an entry, for who manages the namespace: the registry service asks nobody who calls. An import that
 * fails in part is answered as its report, item by item, not as a fault.
 */
public final class RegistryApiService {

    private final ManagementRuntime runtime;

    public RegistryApiService(ManagementRuntime runtime) {
        this.runtime = runtime;
    }

    public List<RegistrySourceView> getSources() {
        return registryService().sources().stream().map(RegistrySourceView::of).toList();
    }

    public RegistrySourceView getSource(String id) {
        return RegistrySourceView.of(stored(id));
    }

    /** Adds the source under {@code id}, or replaces the one that is there. */
    public RegistrySourceView save(String id, RegistrySourceView source) {
        RegistrySourceId sourceId = RegistrySourceId.of(id);
        Long version = registryService().findSource(sourceId).map(RegistrySource::version).orElse(null);
        return RegistrySourceView.of(registryService().saveSource(source.toSource(sourceId, version)));
    }

    public void delete(String id) {
        registryService().deleteSource(stored(id).id());
    }

    /** Reads the source's index anew instead of the copy kept of it. */
    public void refresh(String id) {
        registryService().refresh(stored(id).id());
    }

    /** The entries matching {@code query}, of the kind {@code type} names as the index does, all kinds without one. */
    public List<RegistryEntryView> getEntries(String id, String query, String type) {
        RegistryService registryService = registryService();
        return registryService.search(stored(id).id(), query, kind(type)).stream()
                .map(entry -> RegistryEntryView.of(entry, registryService.status(entry))).toList();
    }

    /** Installs the entry, a package with everything in it; what is there already is skipped unless overwritten. */
    public ImportReport install(String id, String entryId, boolean overwrite) {
        return registryService().importEntry(known(id, entryId), entryId,
                overwrite ? ImportMode.OVERWRITE : ImportMode.SKIP_EXISTING);
    }

    /** Removes what the entry installed, a package with everything in it. */
    public ImportReport remove(String id, String entryId) {
        return registryService().removeEntry(known(id, entryId), entryId, Set.of());
    }

    private static RegistryItemType kind(String type) {
        if (type == null || type.isBlank()) {
            return null;
        }
        return Arrays.stream(RegistryItemType.values()).filter(kind -> kind.wireName().equals(type)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("There is no kind of registry entry \"" + type + "\""));
    }

    private RegistrySourceId known(String id, String entryId) {
        RegistrySourceId sourceId = stored(id).id();
        registryService().index(sourceId).find(entryId).orElseThrow(() -> new RequestRefusedException(
                RequestRefusedException.Reason.NOT_FOUND, "The registry " + id + " has no entry " + entryId));
        return sourceId;
    }

    private RegistrySource stored(String id) {
        return registryService().findSource(RegistrySourceId.of(id)).orElseThrow(() -> new RequestRefusedException(
                RequestRefusedException.Reason.NOT_FOUND, "No such registry: " + id));
    }

    private RegistryService registryService() {
        runtime.accessGuard().require(AccessAction.MANAGE,
                AccessResource.Namespace.of(runtime.scope().namespace().value()));
        return runtime.find(RegistryService.class).orElseThrow(() -> new NotConfiguredException("A registry"));
    }
}
