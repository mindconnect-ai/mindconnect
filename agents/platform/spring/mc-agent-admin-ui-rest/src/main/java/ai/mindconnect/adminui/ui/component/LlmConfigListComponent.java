package ai.mindconnect.adminui.ui.component;

import ai.mindconnect.chatui.ui.UiComponent;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.LlmConfigId;
import ai.mindconnect.ui.model.UiAction;
import ai.mindconnect.ui.model.UiList;

import java.util.List;
import java.util.Set;

/**
 * Top-level list of all LLM configurations. Each item links to
 * its detail view; a header action opens the "new config" form, each
 * row has a Delete action — but a config of the application's
 * configuration, which is marked as such and cannot be deleted here.
 */
public final class LlmConfigListComponent implements UiComponent {

    private final List<LlmConfig> configs;
    private final Set<LlmConfigId> fromConfiguration;

    /** @param fromConfiguration the configs among them that the application's configuration states */
    public LlmConfigListComponent(List<LlmConfig> configs, Set<LlmConfigId> fromConfiguration) {
        this.configs = configs;
        this.fromConfiguration = fromConfiguration;
    }

    @Override
    public String id() {
        return "llm-config-list";
    }

    @Override
    public UiList render() {
        var list = UiList.of(id(), "LLM Configurations")
                .icon("ai")
                .action(UiAction.primary("create", "New LLM Config").icon("add")
                        .dispatch("GET", "/admin/api/llm-configs/new"));

        for (LlmConfig c : configs) {
            String description = c.isAlias()
                    ? "alias → " + c.delegatesTo()
                    : (c.provider() != null ? c.provider().id() : "?") + " · " + c.model();
            if (fromConfiguration.contains(c.id())) {
                list.item(UiList.Item.of(c.id().value(), c.name())
                        .description(description + " · " + LlmConfigDetailComponent.FROM_CONFIGURATION)
                        .href("/admin/llm-configs/" + c.id().value()));
                continue;
            }
            list.item(
                UiList.Item.of(c.id().value(), c.name())
                    .description(description)
                    .href("/admin/llm-configs/" + c.id().value())
                    .action(UiAction.danger("delete", "Delete").icon("delete")
                            .confirm("Delete config '" + c.name() + "'?")
                            .dispatch("DELETE", "/admin/api/llm-configs/" + c.id().value()))
            );
        }
        return list;
    }
}
