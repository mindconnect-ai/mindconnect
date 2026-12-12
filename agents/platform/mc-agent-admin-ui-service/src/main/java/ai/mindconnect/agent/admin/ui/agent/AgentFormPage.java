package ai.mindconnect.agent.admin.ui.agent;

import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.llm.management.port.in.LlmConfigService;
import ai.mindconnect.ui.model.UiPage;

/** Agent screens: the agent create/edit page, one page for both modes. */
final class AgentFormPage {

    private final ManagedAgent agent;
    private final LlmConfigService llmConfigService;
    private final String defaultModel;
    private final java.util.List<ManagedAgent> all;
    private final com.fasterxml.jackson.databind.ObjectMapper objectMapper;
    private final ai.mindconnect.agent.management.skill.port.out.SkillRepository skillRepository;

    public AgentFormPage(ManagedAgent agent,
                          LlmConfigService llmConfigService,
                          String defaultModel,
                          java.util.List<ManagedAgent> all,
                          com.fasterxml.jackson.databind.ObjectMapper objectMapper,
                          ai.mindconnect.agent.management.skill.port.out.SkillRepository skillRepository) {
        this.agent = agent;
        this.llmConfigService = llmConfigService;
        this.defaultModel = defaultModel;
        this.all = all;
        this.objectMapper = objectMapper;
        this.skillRepository = skillRepository;
    }

    public UiPage render() {
        String url = agent == null
                ? AgentListPage.NAVIGATE + "/new"
                : AgentListPage.NAVIGATE + "/" + agent.id().value() + "/edit";
        return UiPage.of(url,
                new AgentFormComponent(agent, llmConfigService, defaultModel, all, objectMapper,
                        skillRepository).render());
    }
}
