package ai.mindconnect.agent.loop.adapter.llm;

import java.util.List;

import ai.mindconnect.agent.loop.domain.LlmAnswer;
import ai.mindconnect.agent.loop.domain.LlmPrompt;
import ai.mindconnect.agent.loop.domain.ModelSettings;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.llm.builder.LlmGatewayBuilder;
import ai.mindconnect.llm.management.api.domain.LlmConfig;
import ai.mindconnect.llm.management.api.domain.StandardLlmModelProvider;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** One config as the loop's model, with the runtime behind it: closing the model ends the runtime's model bundles. */
class LlmModelTest {

    private static LlmPrompt hello() {
        return new LlmPrompt(ModelSettings.NONE, "", List.of(), List.of(TurnMessage.user("Hi")));
    }

    private static LlmModel echoModel() {
        LlmConfig config = LlmConfig.builder()
                .provider(StandardLlmModelProvider.OPENAI)
                .model("gpt-test")
                .apiKey("secret")
                .build();
        return new LlmModel(new LlmGatewayBuilder().modelBundle(new EchoModelBundle()).config(config).build(), List.of(config), config.name());
    }

    @Test
    void an_agent_without_a_model_runs_on_the_one_config_through_the_runtime_behind_it() {
        try (LlmModel model = echoModel()) {
            LlmAnswer answer = model.ask("r1", "s1", hello(), event -> { });

            assertThat(answer.message()).extracting(TurnMessage::text).containsExactly("gpt-test with secret");
        }
    }

    @Test
    void the_key_comes_from_the_environment_unless_given() {
        assertThat(LlmConfig.builder()
                .provider(StandardLlmModelProvider.OPENAI)
                .model("gpt-test")
                .apiKey("${OPENAI_API_KEY}")
                .build().apiKey()).isEqualTo("${OPENAI_API_KEY}");
        assertThat(LlmConfig.builder()
                .provider(StandardLlmModelProvider.OPENAI)
                .model("gpt-test")
                .apiKey("${OPENAI_API_KEY}")
                .build().name()).as("one name: the model's").isEqualTo("gpt-test");
    }

    @Test
    void closing_the_model_closes_the_providers_behind_it() {
        int before = EchoModelBundle.closes.get();

        echoModel().close();

        assertThat(EchoModelBundle.closes.get()).isEqualTo(before + 1);
    }
}
