package ai.mindconnect.adminui.ui.controller;

import ai.mindconnect.adminui.ui.component.AgentFormComponent;
import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.ModelSettings;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.chatui.ui.controller.FormBody;
import ai.mindconnect.llm.adapter.memory.InMemoryLlmConfigRepository;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;
import ai.mindconnect.llm.management.port.out.LlmScopeSupplier;
import ai.mindconnect.ui.model.UiField;
import ai.mindconnect.ui.model.UiForm;
import ai.mindconnect.ui.model.UiStack;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Saving the agent form as it was opened changes nothing: a default the form shows for a setting the
 * agent does not have is not written as the agent's own. Emptying the memory field takes the setting away.
 */
class AgentFormUntouchedTest {

    private final ObjectMapper json = new ObjectMapper();
    private final InMemoryLlmConfigRepository llmConfigs = new InMemoryLlmConfigRepository(LlmScopeSupplier.local());

    private static ManagedAgent agent(ModelSettings model, Map<String, Object> metadata) {
        return new ManagedAgent(AgentId.random(),
                new AgentDefinition("scout", "d", "prompt", model, List.of(), 5, metadata),
                Optional.empty(), Optional.empty(), Optional.empty(), ManagedAgent.Status.ACTIVE, Optional.empty(),
                Optional.empty(), 0);
    }

    /** What a browser sends for the form as rendered: a select without a value sends its first option. */
    private Map<String, Object> untouched(ManagedAgent agent) {
        var rendered = (UiStack) new AgentFormComponent(agent, llmConfigs, List.of(agent), json, null).render();
        UiForm form = rendered.getChildren().stream()
                .filter(UiForm.class::isInstance).map(UiForm.class::cast).findFirst().orElseThrow();
        Map<String, Object> body = new HashMap<>();
        for (UiField field : form.getFields()) {
            Object value = field.getValue();
            if (field.getFieldType() == UiField.FieldType.SELECT) {
                List<String> options = field.getOptions().stream().map(UiField.Option::getValue).toList();
                value = options.contains(String.valueOf(value)) ? value : options.isEmpty() ? "" : options.get(0);
            } else if (field.getFieldType() == UiField.FieldType.MULTISELECT) {
                value = field.selectedValues();
            } else if (value == null && field.getFieldType() != UiField.FieldType.BOOLEAN) {
                value = "";
            }
            body.put(field.getId(), value);
        }
        return body;
    }

    private ManagedAgent saved(ManagedAgent agent, Map<String, Object> body) {
        return new AgentForm(json).agent(agent, new FormBody(body));
    }

    @Test
    void anAgentWithoutAMemorySettingStillHasNoneAfterAnUntouchedSave() {
        ManagedAgent agent = agent(ModelSettings.ofModel("cfg"), Map.of());

        assertThat(saved(agent, untouched(agent)).definition().metadata()).doesNotContainKey("memory");
    }

    @Test
    void aMemorySettingOfItsOwnIsKeptByAnUntouchedSave() {
        ManagedAgent agent = agent(ModelSettings.ofModel("cfg"),
                Map.of("memory", Map.of("strategy", "window", "maxMessages", 12)));

        assertThat(saved(agent, untouched(agent)).definition().metadata())
                .containsEntry("memory", Map.of("strategy", "window", "maxMessages", 12));
    }

    @Test
    void emptyingTheMemoryFieldTakesTheSettingAway() {
        ManagedAgent agent = agent(ModelSettings.ofModel("cfg"), Map.of("memory", Map.of("strategy", "window")));
        Map<String, Object> body = untouched(agent);
        body.put("memoryConfig", "  ");

        assertThat(saved(agent, body).definition().metadata()).doesNotContainKey("memory");
    }

    @Test
    void aFormThatSendsNoMemoryFieldLeavesTheSettingAsItIs() {
        ManagedAgent agent = agent(ModelSettings.ofModel("cfg"), Map.of("memory", Map.of("strategy", "full")));

        assertThat(saved(agent, Map.of("name", "scout")).definition().metadata())
                .containsEntry("memory", Map.of("strategy", "full"));
    }

    @Test
    void anAgentWithoutAGroupStillHasNoneAfterAnUntouchedSave() {
        ManagedAgent agent = agent(ModelSettings.ofModel("cfg"), Map.of());

        assertThat(saved(agent, untouched(agent)).group()).isEmpty();
    }

    @Test
    void anAgentOnTheInstallationsModelStaysOnItAfterAnUntouchedSave() {
        llmConfigs.save(LlmConfig.builder().name("cheap")
                .provider(StandardLlmModelProvider.ANTHROPIC).model("m").apiKey("k").build());
        ManagedAgent agent = agent(ModelSettings.NONE, Map.of());

        assertThat(saved(agent, untouched(agent)).definition().modelSettings().model()).isNull();
    }
}
