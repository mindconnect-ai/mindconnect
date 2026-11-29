package ai.mindconnect.agent.loop.builder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;

import org.junit.jupiter.api.Test;

import ai.mindconnect.llm.gateway.api.port.in.LlmChatGateway;
import ai.mindconnect.llm.management.api.domain.LlmConfig;
import ai.mindconnect.llm.management.api.domain.StandardLlmModelProvider;

/** How the builders read {@code model(LlmConfig...)}: several configs, the first the default unless one is named. */
class ModelChoiceTest {

    private static final LlmConfig FAST = LlmConfig.builder()
            .name("fast")
            .provider(StandardLlmModelProvider.OPENAI)
            .model("gpt-5.4-mini")
            .apiKey("key")
            .build();
    private static final LlmConfig BIG = LlmConfig.builder()
            .name("big")
            .provider(StandardLlmModelProvider.ANTHROPIC)
            .model("claude-opus-4-8")
            .apiKey("key")
            .build();
    private static final LlmChatGateway GATEWAY = (request, handler, cancellation, listener) -> { };

    @Test
    void of_two_configs_the_first_is_the_default() {
        ModelChoice choice = new ModelChoice(List.of(FAST, BIG), null, null, null);

        choice.check();
        assertThat(choice.defaultConfig()).isEqualTo("fast");
    }

    @Test
    void a_default_model_picks_another_of_the_configs() {
        ModelChoice choice = new ModelChoice(List.of(FAST, BIG), null, "big", null);

        choice.check();
        assertThat(choice.defaultConfig()).isEqualTo("big");
    }

    @Test
    void a_default_model_naming_none_of_the_configs_is_refused() {
        assertThatThrownBy(() -> new ModelChoice(List.of(FAST, BIG), null, "huge", null).check())
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("huge");
    }

    @Test
    void configs_and_a_chat_gateway_together_are_refused_naming_both() {
        assertThatThrownBy(() -> new ModelChoice(List.of(FAST), GATEWAY, null, null).check())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("model(LlmConfig...)")
                .hasMessageContaining("chatGateway(LlmChatGateway)");
    }
}
