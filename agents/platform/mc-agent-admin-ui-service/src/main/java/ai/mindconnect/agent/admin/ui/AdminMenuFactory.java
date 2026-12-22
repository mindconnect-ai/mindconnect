package ai.mindconnect.agent.admin.ui;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import ai.mindconnect.agent.admin.ui.shell.AdminMenu;
import ai.mindconnect.agent.admin.ui.shell.ExtensionMenuContribution;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.extension.port.in.ExtensionService;
import ai.mindconnect.mcp.gateway.port.in.McpRegistryAdmin;
import ai.mindconnect.agent.ui.shared.MenuRequest;
import ai.mindconnect.ui.model.UiMenuItem;

/**
 * Admin UI: the menu for one request. What the modules contribute and what the enabled extensions declare, without
 * the entries an extension hides, handed to the menu that orders and draws them.
 */
final class AdminMenuFactory {

    private final AdminUiInput input;
    private final ManagementRuntime runtime;

    AdminMenuFactory(AdminUiInput input) {
        this.input = input;
        this.runtime = input.runtime();
    }

    AdminMenu menu(MenuRequest menuRequest) {
        List<UiMenuItem> contributed = input.extensionInput().menuContributions().get().stream()
                .flatMap(contribution -> contribution.items(menuRequest).stream())
                .toList();
        return new AdminMenu(!menuRequest.admin(), runtime.find(McpRegistryAdmin.class).isPresent(),
                input.host().agentRegistryInstalled(), input.host().buildInfo().label(),
                menuEntries(contributed, menuRequest.admin()));
    }

    private List<UiMenuItem> menuEntries(List<UiMenuItem> contributed, boolean admin) {
        Optional<ExtensionService> known = extensionService();
        if (known.isEmpty()) return contributed;
        try {
            return menuEntries(contributed, known.get().list(), admin);
        } catch (IllegalStateException noScope) {
            return contributed;
        }
    }

    static List<UiMenuItem> menuEntries(List<UiMenuItem> contributed, List<ExtensionService.Status> statuses,
                                        boolean admin) {
        List<UiMenuItem> all = new ArrayList<>(contributed);
        all.addAll(ExtensionMenuContribution.entries(statuses, admin));
        Set<String> hidden = ExtensionService.hiddenMenuEntries(statuses);
        return visibleEntries(all, hidden::contains);
    }

    static List<UiMenuItem> visibleEntries(List<UiMenuItem> entries, Predicate<String> hidden) {
        List<UiMenuItem> kept = new ArrayList<>();
        for (UiMenuItem entry : entries) {
            if (hidden.test(entry.getId())) continue;
            if (!AdminMenu.isGroup(entry)) {
                kept.add(entry);
                continue;
            }
            List<UiMenuItem> children = entry.getChildren().stream()
                    .filter(child -> child.getId() == null || !hidden.test(child.getId())).toList();
            if (!children.isEmpty()) {
                entry.setChildren(new ArrayList<>(children));
                kept.add(entry);
            }
        }
        return kept;
    }

    private Optional<ExtensionService> extensionService() {
        return runtime.find(ExtensionService.class);
    }
}
