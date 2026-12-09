package ai.mindconnect.adminui.ui.page;

import ai.mindconnect.adminui.ui.AdminPage;
import ai.mindconnect.adminui.ui.component.AgentFormComponent;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.llm.management.port.out.LlmConfigRepository;
import ai.mindconnect.ui.model.UiPage;

/**
 * Agent create/edit form, one page for both modes.
 */
public final class AgentFormPage extends AdminPage {

    private final ManagedAgent agent;
    private final LlmConfigRepository llmConfigRepository;
    private final String defaultModel;
    private final java.util.List<ManagedAgent> all;
    private final com.fasterxml.jackson.databind.ObjectMapper objectMapper;
    private final ai.mindconnect.agent.skill.port.out.SkillRepository skillRepository;

    /**
     * @param agent        {@code null} for the new-agent form
     * @param defaultModel the config a new agent starts on; {@code null} where the installation has none
     */
    public AgentFormPage(ManagedAgent agent,
                          LlmConfigRepository llmConfigRepository,
                          String defaultModel,
                          java.util.List<ManagedAgent> all,
                          com.fasterxml.jackson.databind.ObjectMapper objectMapper,
                          ai.mindconnect.agent.skill.port.out.SkillRepository skillRepository) {
        this.agent = agent;
        this.llmConfigRepository = llmConfigRepository;
        this.defaultModel = defaultModel;
        this.all = all;
        this.objectMapper = objectMapper;
        this.skillRepository = skillRepository;
    }

    @Override
    public UiPage render() {
        String url = agent == null
                ? "/admin/agents/new"
                : "/admin/agents/" + agent.id().value() + "/edit";
        return UiPage.of(url,
                new AgentFormComponent(agent, llmConfigRepository, defaultModel, all, objectMapper,
                        skillRepository).render());
    }
}
