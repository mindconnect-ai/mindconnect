package ai.mindconnect.agent.api.service.registry;

import ai.mindconnect.agent.registry.domain.RegistryEntry;
import ai.mindconnect.agent.registry.port.in.RegistryService;

/**
 * An entry of a registry with where it stands in the caller's namespace: whether this installation can install
 * its kind ({@code installable}) and whether it is there already ({@code present}).
 */
public record RegistryEntryView(RegistryEntry entry, boolean installable, boolean present) {

    static RegistryEntryView of(RegistryEntry entry, RegistryService.EntryStatus status) {
        return new RegistryEntryView(entry, status.installable(), status.present());
    }
}
