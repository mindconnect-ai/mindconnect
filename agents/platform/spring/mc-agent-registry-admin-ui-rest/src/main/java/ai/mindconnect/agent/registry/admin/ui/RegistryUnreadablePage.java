package ai.mindconnect.agent.registry.admin.ui;

import ai.mindconnect.agent.registry.domain.RegistrySource;
import ai.mindconnect.ui.model.UiPage;
import ai.mindconnect.ui.model.UiAction;
import ai.mindconnect.ui.model.UiList;
import ai.mindconnect.ui.model.UiNode;

/**
 * A registry that could not be read — the wrong ref, a moved index, a private
 * repository whose token is not set, no outbound access at all.
 *
 * <p>Its own screen rather than a toast: the reason is the whole message, and
 * the two useful next steps (edit the registry, try again) belong next to it.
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
                        .onClick(RegistryRoutes.edit(id)))
                .action(UiAction.secondary("back", "All registries").icon("back")
                        .onClick(RegistryRoutes.list()))
                .item(UiList.Item.of("reason", "Cannot read " + source.coordinates())
                        .description(reason == null ? "No reason given." : reason));
    }
}
