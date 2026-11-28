package ai.mindconnect.agent.loop.adapter.llm;

import java.util.List;

import ai.mindconnect.agent.loop.domain.LlmAnswer;
import ai.mindconnect.agent.loop.domain.LlmPrompt;
import ai.mindconnect.agent.loop.domain.ModelSettings;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.llm.management.api.domain.LlmConfig;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** One config as the loop's model, in one statement: the providers come from the classpath, closing ends them. */
class LlmModelTest {

    private static LlmPrompt hello() {
        return new LlmPrompt(ModelSettings.NONE, "", List.of(), List.of(TurnMessage.user("Hi")));
    }

    @Test
    void an_agent_without_a_model_runs_on_the_one_config_through_a_provider_found_on_the_classpath() {
        try (LlmModel model = LlmModel.of(LlmConfig.openAi("gpt-test", "secret"))) {
            LlmAnswer answer = model.ask("r1", "s1", hello(), event -> { });

            assertThat(answer.message()).extracting(TurnMessage::text).containsExactly("gpt-test with secret");
        }
    }

    @Test
    void the_key_comes_from_the_environment_unless_given() {
        assertThat(LlmConfig.openAi("gpt-test").apiKey()).isEqualTo("${OPENAI_API_KEY}");
        assertThat(LlmConfig.openAi("gpt-test").name()).as("one name: the model's").isEqualTo("gpt-test");
    }

    @Test
    void closing_the_model_closes_the_providers_behind_it() {
        int before = EchoGatewayProvider.closes.get();

        LlmModel.of(LlmConfig.openAi("gpt-test", "secret")).close();

        assertThat(EchoGatewayProvider.closes.get()).isEqualTo(before + 1);
    }
}
