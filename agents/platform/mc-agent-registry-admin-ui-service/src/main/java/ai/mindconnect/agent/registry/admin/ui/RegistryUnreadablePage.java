package ai.mindconnect.agent.registry.admin.ui;

import ai.mindconnect.agent.registry.domain.RegistrySource;
import ai.mindconnect.ui.model.UiPage;
import ai.mindconnect.ui.model.UiAction;
import ai.mindconnect.ui.model.UiList;
import ai.mindconnect.ui.model.UiNode;

/**
 * Registry admin UI: the page for a registry that could not be read, with its reason and the edit
 * and retry actions.
 */
final class RegistryUnreadablePage {

    private final RegistrySource source;
    private final String reason;

    RegistryUnreadablePage(RegistrySource source, String reason) {
        this.source = source;
        this.reason = reason;
    }

    UiPage render() {
        return UiPage.of(RegistryListPage.BASE + "/" + source.id().value(), content());
    }

    private UiNode content() {
        String id = source.id().value();
        return UiList.of("registry-unreadable", source.name())
                .icon("box")
                .action(UiAction.primary("retry", "Try again").icon("refresh")
                        .onClick(RegistryCatalogRoutes.refresh(id)))
                .action(UiAction.secondary("edit", "Edit registry").icon("edit")
                        .onClick(RegistrySourceRoutes.edit(id)))
                .action(UiAction.secondary("back", "All registries").icon("back")
                        .onClick(RegistrySourceRoutes.list()))
                .item(UiList.Item.of("reason", "Cannot read " + source.coordinates())
                        .description(reason == null ? "No reason given." : reason));
    }
}
