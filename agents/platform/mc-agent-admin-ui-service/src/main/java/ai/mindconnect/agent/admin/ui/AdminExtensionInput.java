package ai.mindconnect.agent.admin.ui;

import ai.mindconnect.agent.ui.shared.LiveParticipant;
import ai.mindconnect.agent.ui.shared.MenuContribution;
import ai.mindconnect.extension.adapter.classpath.ContributionChecker;
import ai.mindconnect.extension.adapter.classpath.ExtensionAudit;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.ui.assets.SuiAssetRegistry;

import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * Admin UI: what the host's extensions add: their assets, the audit of the classpath they came on, the check of
 * what they contribute, their menu entries, what takes part in the live stream of a page, and the screens of the
 * modules on the classpath; {@link #none()} for a host without extensions. The menu entries and the participants are
 * asked for on every page and every stream: a module that contributes them may be built after the admin UI.
 */
public record AdminExtensionInput(Optional<SuiAssetRegistry> assetRegistry, ExtensionAudit extensionAudit,
                                  Optional<ContributionChecker> contributionChecker,
                                  Supplier<List<MenuContribution>> menuContributions,
                                  Supplier<List<LiveParticipant>> liveParticipants,
                                  List<AdminEndpointContribution> endpointContributions) {

    public AdminExtensionInput {
        endpointContributions = List.copyOf(endpointContributions);
    }

    /** What the extensions of a host add whose runtime was installed in {@code registry}. */
    public static AdminExtensionInput of(PluginRegistry registry, Optional<SuiAssetRegistry> assetRegistry,
                                         Supplier<List<MenuContribution>> menuContributions,
                                         Supplier<List<LiveParticipant>> liveParticipants,
                                         List<AdminEndpointContribution> endpointContributions) {
        return new AdminExtensionInput(assetRegistry, registry.find(ExtensionAudit.class).orElseGet(ExtensionAudit::clean),
                registry.find(ContributionChecker.class), menuContributions, liveParticipants, endpointContributions);
    }

    public static AdminExtensionInput none() {
        return new AdminExtensionInput(Optional.empty(), ExtensionAudit.clean(), Optional.empty(), List::of, List::of,
                List.of());
    }
}
