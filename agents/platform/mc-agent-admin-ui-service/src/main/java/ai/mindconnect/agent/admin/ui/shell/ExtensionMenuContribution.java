package ai.mindconnect.agent.admin.ui.shell;

import ai.mindconnect.extension.domain.ExtensionManifest;
import ai.mindconnect.extension.port.in.ExtensionService;

import java.util.ArrayList;
import java.util.List;

import ai.mindconnect.ui.model.UiMenuItem;

/**
 * Admin shell: the sidebar entries the extension manifests declare, after those of the
 * contribution beans.
 */
public final class ExtensionMenuContribution {

    private ExtensionMenuContribution() {
    }

    public static List<UiMenuItem> entries(List<ExtensionService.Status> statuses, boolean admin) {
        List<UiMenuItem> links = new ArrayList<>();
        List<UiMenuItem> grouped = new ArrayList<>();
        for (ExtensionService.Status status : statuses) {
            if (!status.enabled()) continue;
            for (ExtensionManifest.Ui.MenuEntry entry : status.manifest().contributes().ui().menu()) {
                if (!entry.isRenderable()) continue;
                if (!admin && !entry.forUsers()) continue;
                UiMenuItem link = UiMenuItem.link(entry.id(), entry.label(), entry.href()).icon(entry.icon());
                if (isBlank(entry.group())) {
                    links.add(link);
                } else {
                    grouped.add(UiMenuItem.group(entry.group(),
                            isBlank(entry.groupLabel()) ? entry.group() : entry.groupLabel(), link)
                            .icon(isBlank(entry.groupIcon()) ? null : entry.groupIcon()));
                }
            }
        }
        List<UiMenuItem> all = new ArrayList<>(links);
        all.addAll(grouped);
        return all;
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
