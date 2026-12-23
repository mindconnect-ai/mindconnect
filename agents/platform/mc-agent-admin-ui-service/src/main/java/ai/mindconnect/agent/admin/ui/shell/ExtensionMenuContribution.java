package ai.mindconnect.agent.admin.ui.shell;

import ai.mindconnect.extension.domain.ExtensionManifest;
import ai.mindconnect.extension.port.in.ExtensionService;

import java.util.ArrayList;
import java.util.List;

/**
 * Admin shell: the sidebar entries the extension manifests declare, after those of the
 * contribution beans.
 */
public final class ExtensionMenuContribution {

    private ExtensionMenuContribution() {
    }

    public static List<AdminMenuContribution.Entry> entries(List<ExtensionService.Status> statuses, boolean admin) {
        List<AdminMenuContribution.Entry> links = new ArrayList<>();
        List<AdminMenuContribution.Entry> grouped = new ArrayList<>();
        for (ExtensionService.Status status : statuses) {
            if (!status.enabled()) continue;
            for (ExtensionManifest.Ui.MenuEntry entry : status.manifest().contributes().ui().menu()) {
                if (!entry.isRenderable()) continue;
                if (!admin && !entry.forUsers()) continue;
                AdminMenuContribution.Entry link = AdminMenuContribution.Entry.of(entry.id(), entry.label(), entry.href(),
                        entry.icon());
                if (isBlank(entry.group())) {
                    links.add(link);
                } else {
                    grouped.add(AdminMenuContribution.Entry.group(entry.group(),
                            isBlank(entry.groupLabel()) ? entry.group() : entry.groupLabel(),
                            isBlank(entry.groupIcon()) ? null : entry.groupIcon(), List.of(link)));
                }
            }
        }
        List<AdminMenuContribution.Entry> all = new ArrayList<>(links);
        all.addAll(grouped);
        return all;
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
