package ai.mindconnect.agent.admin.ui.llm;

import ai.mindconnect.agent.admin.ui.llm.LlmConfigFormComponent.ModelChoice;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.ui.model.UiNode;
import ai.mindconnect.ui.model.UiPage;
import ai.mindconnect.ui.model.UiStack;

import java.util.List;

/** LLM config screens: the create/edit page of a config; a null config is a new one. */
final class LlmConfigFormPage {

    private final LlmConfig config;
    private final List<LlmConfig> allConfigs;
    private final ModelChoice modelChoice;
    private UiNode pricing;

    public LlmConfigFormPage(LlmConfig config, List<LlmConfig> allConfigs, ModelChoice modelChoice) {
        this.config = config;
        this.allConfigs = allConfigs;
        this.modelChoice = modelChoice;
    }

    public LlmConfigFormPage pricing(UiNode pricing) {
        this.pricing = pricing;
        return this;
    }

    public UiPage render() {
        String url = config == null
                ? LlmConfigListPage.NAVIGATE + "/new"
                : LlmConfigListPage.NAVIGATE + "/" + config.id().value() + "/edit";
        UiNode form = new LlmConfigFormComponent(config, allConfigs, modelChoice).render();
        if (config == null || pricing == null) return UiPage.of(url, form);
        return UiPage.of(url, UiStack.of("llm-config-page").gap(16).child(form).child(pricing));
    }
}
