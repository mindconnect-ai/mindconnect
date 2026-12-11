package ai.mindconnect.agent.admin.ui.component;

import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.LlmConfigType;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** The config type's settings group is titled with the type's label. */
class LlmConfigTypeLabelTest {

    private static final LlmConfig CONFIG = LlmConfig.of("c", StandardLlmModelProvider.ANTHROPIC, "m")
            .withApiKey("k");

    @Test
    void theSettingsGroupIsNamedAfterTheTypeLabel() {
        assertThat(LlmConfigFormComponent.typeGroup(LlmConfigType.CHAT, CONFIG, null, List.of(CONFIG))
                .getTitle()).isEqualTo("Chat settings");
        assertThat(LlmConfigFormComponent.typeGroup(LlmConfigType.SPEECH_TO_TEXT, CONFIG, null, List.of(CONFIG))
                .getTitle()).isEqualTo("Speech to text settings");
    }
}
