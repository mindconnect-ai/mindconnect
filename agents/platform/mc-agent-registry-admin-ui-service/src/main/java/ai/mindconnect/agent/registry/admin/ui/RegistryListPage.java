package ai.mindconnect.agent.registry.admin.ui;

import ai.mindconnect.agent.registry.domain.RegistrySource;
import ai.mindconnect.ui.model.UiPage;
import ai.mindconnect.ui.model.UiAction;
import ai.mindconnect.ui.model.UiList;

import java.util.List;

/**
 * Registry admin UI: the list of registries this installation knows, with repository, ref and
 * whether each is switched on.
 */
final class RegistryListPage {

    static final String BASE = "/registry";

    private final List<RegistrySource> sources;

    RegistryListPage(List<RegistrySource> sources) {
        this.sources = sources;
    }

    UiPage render() {
        return UiPage.of(BASE, content());
    }

    private UiList content() {
        UiList list = UiList.of("registry-list", "Registries")
                .icon("box")
                .action(UiAction.primary("add", "Add registry").icon("add")
                        .onClick(RegistrySourceRoutes.newSource()));

        if (sources.isEmpty()) {
            list.item(UiList.Item.of("none", "No registry configured")
                    .description("A registry is a GitHub project holding an index of LLM configs, "
                            + "agents, workflows and packages. Add one by its owner/repo — "
                            + "pin a tag for a registry you do not control."));
            return list;
        }

        for (RegistrySource source : sources) {
            list.item(UiList.Item.of(source.id().value(), source.name())
                    .icon("box")
                    .description(repositoryIndexAndAccess(source))
                    .href(BASE + "/" + source.id().value())
                    .action(UiAction.secondary("edit-" + source.id().value(), "Edit").icon("edit")
                            .onClick(RegistrySourceRoutes.edit(source.id().value())))
                    .action(UiAction.danger("delete-" + source.id().value(), "Remove").icon("delete")
                            .confirm("Remove the registry '" + source.name() + "'? "
                                    + "What was imported from it stays.")
                            .onClick(RegistrySourceRoutes.delete(source.id().value()))));
        }
        return list;
    }

    private static String repositoryIndexAndAccess(RegistrySource source) {
        StringBuilder text = new StringBuilder(source.coordinates());
        if (!RegistrySource.DEFAULT_INDEX_PATH.equals(source.indexPath())) {
            text.append(" · ").append(source.indexPath());
        }
        if (source.tokenEnvVar() != null) {
            text.append(" · private (").append(source.tokenEnvVar()).append(')');
        }
        if (!source.enabled()) {
            text.append(" · disabled");
        }
        return text.toString();
    }
}
