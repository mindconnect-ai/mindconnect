package ai.mindconnect.chatui.ui.component;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.chatui.ChatFixture;
import ai.mindconnect.chatui.ui.component.ChatSettingsComponent.Values;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;
import ai.mindconnect.ui.model.UiField;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Apply on the chat's settings as they were opened leaves the chat on its agent: the installation's
 * model, which an agent that names none runs on, is not written into a definition of the chat's own.
 */
class ChatSettingsUntouchedTest {

    private static final ManagedAgent ON_THE_DEFAULT = ChatFixture.agent("helper", "d", "You help.", null);
    private static final LlmConfig CHEAP = LlmConfig.builder().name("cheap")
            .provider(StandardLlmModelProvider.ANTHROPIC).model("m").apiKey("k").build();

    /** What a browser sends for the model field as rendered: a select without that value sends its first option. */
    private static String sentModel(ChatSettingsComponent dialog) {
        UiField field = dialog.render().getFields().stream()
                .filter(f -> "llmConfigName".equals(f.getId())).findFirst().orElseThrow();
        List<String> options = field.getOptions().stream().map(UiField.Option::getValue).toList();
        return options.contains(String.valueOf(field.getValue())) ? (String) field.getValue() : options.get(0);
    }

    @Test
    void anAgentOnTheInstallationsModelIsStillReferredToAfterAnUntouchedApply() {
        var dialog = new ChatSettingsComponent(SessionId.of("s-1"), List.of(CHEAP), List.of(ON_THE_DEFAULT),
                ChatAgent.model(ON_THE_DEFAULT), ChatAgent.id(ON_THE_DEFAULT), "You help.");

        var applied = ChatSettingsComponent.applied(ON_THE_DEFAULT, ChatAgent.id(ON_THE_DEFAULT), ON_THE_DEFAULT,
                new Values(sentModel(dialog), "You help."));

        assertThat(applied).isEqualTo(new ChatSettingsComponent.Applied(ChatAgent.id(ON_THE_DEFAULT), null));
    }
}
