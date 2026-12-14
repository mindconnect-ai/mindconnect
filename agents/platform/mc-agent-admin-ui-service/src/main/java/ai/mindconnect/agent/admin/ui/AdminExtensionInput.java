package ai.mindconnect.agent.admin.ui;

import ai.mindconnect.agent.admin.ui.shell.AdminMenuContribution;
import ai.mindconnect.extension.adapter.classpath.ContributionChecker;
import ai.mindconnect.extension.adapter.classpath.ExtensionAudit;
import ai.mindconnect.ui.assets.SuiAssetRegistry;

import java.util.List;
import java.util.Optional;

/**
 * Admin UI: what the host's extensions add: their assets, the audit of the classpath they came on, the check of
 * what they contribute and their own menu entries; {@link #none()} for a host without extensions.
 */
public record AdminExtensionInput(Optional<SuiAssetRegistry> assetRegistry, ExtensionAudit extensionAudit,
                                  Optional<ContributionChecker> contributionChecker,
                                  List<AdminMenuContribution> menuContributions) {

    public AdminExtensionInput {
        menuContributions = List.copyOf(menuContributions);
    }

    public static AdminExtensionInput none() {
        return new AdminExtensionInput(Optional.empty(), ExtensionAudit.clean(), Optional.empty(), List.of());
    }
}
