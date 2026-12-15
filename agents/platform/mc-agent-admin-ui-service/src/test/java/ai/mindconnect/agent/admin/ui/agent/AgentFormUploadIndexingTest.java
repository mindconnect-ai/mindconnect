package ai.mindconnect.agent.admin.ui.agent;

import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.management.attachment.SessionAttachmentService.Indexing;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.ui.shared.FormBody;
import ai.mindconnect.llm.management.adapter.memory.InMemoryLlmConfigRepository;
import ai.mindconnect.llm.management.adapter.memory.InMemoryLlmPriceRepository;
import ai.mindconnect.llm.management.service.DefaultLlmConfigService;
import ai.mindconnect.scope.TenantScope;
import ai.mindconnect.ui.model.UiField;
import ai.mindconnect.ui.model.UiForm;
import ai.mindconnect.ui.model.UiNode;
import ai.mindconnect.ui.model.UiStack;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The agent form shows whether uploads to the agent's chats are added to the search index as a checkbox, off for an
 * agent that says nothing, and saves it into the agent's metadata beside what else it holds.
 */
class AgentFormUploadIndexingTest {

    private final DefaultLlmConfigService configs = new DefaultLlmConfigService(
            new InMemoryLlmConfigRepository(TenantScope.local()), new InMemoryLlmPriceRepository(TenantScope.local()));

    private static ManagedAgent agent(Map<String, Object> metadata) {
        AgentDefinition definition = AgentDefinition.of("scout", "chat").withMetadata(metadata);
        return new ManagedAgent(AgentId.random(), definition, Optional.empty(), Optional.empty(), Optional.empty(),
                ManagedAgent.Status.ACTIVE, Optional.empty(), Optional.empty(), 0);
    }

    private UiNode rendered(ManagedAgent agent) {
        return new AgentFormComponent(agent, configs, null, List.of(), new ObjectMapper(), null).render();
    }

    private UiField checkbox(ManagedAgent agent) {
        UiForm form = ((UiStack) rendered(agent)).getChildren().stream()
                .filter(UiForm.class::isInstance).map(UiForm.class::cast).findFirst().orElseThrow();
        return form.getFields().stream()
                .filter(field -> Indexing.METADATA_KEY.equals(field.getId())).findFirst().orElseThrow();
    }

    private ManagedAgent saved(ManagedAgent agent, boolean ticked) {
        Map<String, Object> body = new HashMap<>(Map.of("name", "scout", "llmConfigName", "chat",
                Indexing.METADATA_KEY, ticked));
        return new AgentFormReader(new ObjectMapper()).edit(rendered(agent), new FormBody(body)).apply(agent);
    }

    @Test
    void an_agent_that_says_nothing_shows_the_box_unticked_and_ticking_it_indexes_uploads() {
        ManagedAgent agent = agent(Map.of("callable", false));

        assertThat(checkbox(agent).getLabel()).isEqualTo("Add uploaded files to the search index");
        assertThat(checkbox(agent).getValue()).isEqualTo(false);

        ManagedAgent changed = saved(agent, true);

        assertThat(changed.definition().metadata()).containsEntry(Indexing.METADATA_KEY, "SEARCH_INDEX")
                .containsEntry("callable", false);
        assertThat(checkbox(changed).getValue()).isEqualTo(true);
    }

    @Test
    void unticking_takes_the_setting_out() {
        ManagedAgent agent = agent(Map.of(Indexing.METADATA_KEY, "SEARCH_INDEX", "callable", false));

        ManagedAgent changed = saved(agent, false);

        assertThat(changed.definition().metadata()).doesNotContainKey(Indexing.METADATA_KEY)
                .containsEntry("callable", false);
    }
}
