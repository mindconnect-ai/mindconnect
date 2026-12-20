package ai.mindconnect.agent.admin.ui;

import ai.mindconnect.agent.admin.ui.shell.AdminMenuContribution;
import ai.mindconnect.agent.admin.ui.shell.ChatNavigation;
import ai.mindconnect.extension.adapter.classpath.ContributionChecker;
import ai.mindconnect.extension.adapter.classpath.ExtensionAudit;
import ai.mindconnect.ui.assets.SuiAssetRegistry;

import java.util.List;
import java.util.Optional;

/**
 * Admin UI: what the host's extensions add: their assets, the audit of the classpath they came on, the check of
 * what they contribute, their own menu entries and the chats an embedded chat lists in the menu; {@link #none()}
 * for a host without extensions.
 */
public record AdminExtensionInput(Optional<SuiAssetRegistry> assetRegistry, ExtensionAudit extensionAudit,
                                  Optional<ContributionChecker> contributionChecker,
                                  List<AdminMenuContribution> menuContributions,
                                  ChatNavigation chatNavigation) {

    public AdminExtensionInput {
        menuContributions = List.copyOf(menuContributions);
    }

    public static AdminExtensionInput none() {
        return new AdminExtensionInput(Optional.empty(), ExtensionAudit.clean(), Optional.empty(), List.of(),
                ChatNavigation.NONE);
    }
}
