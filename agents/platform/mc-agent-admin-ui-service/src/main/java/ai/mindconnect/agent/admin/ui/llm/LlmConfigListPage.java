package ai.mindconnect.agent.admin.ui.llm;

import ai.mindconnect.agent.admin.ui.route.LlmConfigRoutes;
import ai.mindconnect.ui.model.UiPage;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.LlmConfigId;
import ai.mindconnect.ui.model.UiAction;
import ai.mindconnect.ui.model.UiList;

import java.util.List;
import java.util.Set;

/**
 * The list of all LLM configurations. A config of the application's
 * configuration is marked and cannot be deleted here.
 */
public final class LlmConfigListPage {

    public static final String NAVIGATE = "/admin/llm-configs";

    private final List<LlmConfig> configs;
    private final Set<LlmConfigId> fromConfiguration;

    public LlmConfigListPage(List<LlmConfig> configs, Set<LlmConfigId> fromConfiguration) {
        this.configs = configs;
        this.fromConfiguration = fromConfiguration;
    }

    private String id() {
        return "llm-config-list";
    }

    public UiPage render() {
        return UiPage.of(NAVIGATE, content());
    }

    private UiList content() {
        var list = UiList.of(id(), "LLM Configurations")
                .icon("ai")
                .action(UiAction.primary("create", "New LLM Config").icon("add")
                        .onClick(LlmConfigRoutes.newForm()));

        for (LlmConfig c : configs) {
            String description = c.isAlias()
                    ? "alias → " + c.delegatesTo()
                    : (c.provider() != null ? c.provider().id() : "?") + " · " + c.model();
            if (fromConfiguration.contains(c.id())) {
                list.item(UiList.Item.of(c.id().value(), c.name())
                        .description(description + " · " + LlmConfigDetailPage.FROM_CONFIGURATION)
                        .href(NAVIGATE + "/" + c.id().value()));
                continue;
            }
            list.item(
                UiList.Item.of(c.id().value(), c.name())
                    .description(description)
                    .href(NAVIGATE + "/" + c.id().value())
                    .action(UiAction.danger("delete", "Delete").icon("delete")
                            .confirm("Delete config '" + c.name() + "'?")
                            .onClick(LlmConfigRoutes.delete(c.id().value())))
            );
        }
        return list;
    }
}
