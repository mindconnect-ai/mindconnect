package ai.mindconnect.agent.admin.ui.page;

import ai.mindconnect.agent.admin.ui.AdminPage;
import ai.mindconnect.agent.admin.ui.component.LlmConfigFormComponent;
import ai.mindconnect.agent.admin.ui.component.LlmConfigFormComponent.ModelChoice;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.ui.model.UiNode;
import ai.mindconnect.ui.model.UiPage;
import ai.mindconnect.ui.model.UiStack;

import java.util.List;

/**
 * LLM configuration create/edit form; a {@code null} config is a new one.
 */
public final class LlmConfigFormPage extends AdminPage {

    private final LlmConfig config;
    private final List<LlmConfig> allConfigs;
    private final ModelChoice modelChoice;
    private UiNode pricing;

    public LlmConfigFormPage(LlmConfig config, List<LlmConfig> allConfigs) {
        this(config, allConfigs, ModelChoice.none());
    }

    /**
     * @param modelChoice the model list the form's Model field offers — from LM
     *               Studio, from the provider's own listing, or none
     */
    public LlmConfigFormPage(LlmConfig config, List<LlmConfig> allConfigs, ModelChoice modelChoice) {
        this.config = config;
        this.allConfigs = allConfigs;
        this.modelChoice = modelChoice;
    }

    /** The config's Pricing section under the form — its own form, not part of this one; null for none. */
    public LlmConfigFormPage pricing(UiNode pricing) {
        this.pricing = pricing;
        return this;
    }

    @Override
    public UiPage render() {
        String url = config == null
                ? "/admin/llm-configs/new"
                : "/admin/llm-configs/" + config.id().value() + "/edit";
        UiNode form = new LlmConfigFormComponent(config, allConfigs, modelChoice).render();
        if (config == null || pricing == null) return UiPage.of(url, form);
        return UiPage.of(url, UiStack.of("llm-config-page").gap(16).child(form).child(pricing));
    }
}
