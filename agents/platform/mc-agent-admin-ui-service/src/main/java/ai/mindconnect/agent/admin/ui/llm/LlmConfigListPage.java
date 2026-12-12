package ai.mindconnect.agent.admin.ui.llm;

import ai.mindconnect.agent.admin.ui.common.AdminPage;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.LlmConfigId;
import ai.mindconnect.ui.model.UiPage;

import java.util.List;
import java.util.Set;

/** List of all LLM configurations at {@code /admin/llm-configs}. */
final class LlmConfigListPage extends AdminPage {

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
