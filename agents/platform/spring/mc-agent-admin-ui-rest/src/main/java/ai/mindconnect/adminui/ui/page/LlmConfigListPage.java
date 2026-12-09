package ai.mindconnect.adminui.ui.page;

import ai.mindconnect.adminui.ui.AdminPage;
import ai.mindconnect.adminui.ui.component.LlmConfigListComponent;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.LlmConfigId;
import ai.mindconnect.ui.model.UiPage;

import java.util.List;
import java.util.Set;

/** List of all LLM configurations at {@code /admin/llm-configs}. */
public final class LlmConfigListPage extends AdminPage {

    private final List<LlmConfig> configs;
    private final Set<LlmConfigId> fromConfiguration;

    /** @param fromConfiguration the configs among them that the application's configuration states */
    public LlmConfigListPage(List<LlmConfig> configs, Set<LlmConfigId> fromConfiguration) {
        this.configs = configs;
        this.fromConfiguration = fromConfiguration;
    }

    @Override
    public UiPage render() {
        return UiPage.of("/admin/llm-configs",
                new LlmConfigListComponent(configs, fromConfiguration).render());
    }
}
