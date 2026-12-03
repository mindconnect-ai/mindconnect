package ai.mindconnect.agent.loop.builder;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.LlmAnswer;
import ai.mindconnect.agent.loop.domain.LlmPrompt;
import ai.mindconnect.agent.loop.domain.ModelSettings;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.port.out.ModelGateway;
import ai.mindconnect.common.assembly.CloseableGroup;
import ai.mindconnect.llm.builder.LlmGatewayBuilder;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;

/**
 * Configs as the loop's model: the chat gateway of an LLM runtime behind it, whose bundle goes to
 * what the builder closes — once, with the loop.
 */
class LoopAdapterFactoryTest {

    private static final LlmConfig CONFIG = LlmConfig.builder()
            .provider(StandardLlmModelProvider.OPENAI)
            .model("gpt-test")
            .apiKey("secret")
            .build();

    private static ModelGateway echoModel(List<AutoCloseable> closing) {
        return LoopAdapterFactory.llmModel(new LlmGatewayBuilder().modelBundle(new EchoModelBundle()).config(CONFIG)
                .build(), List.of(CONFIG), CONFIG.name(), closing);
    }

    @Test
    void an_agent_without_a_model_runs_on_the_default_config_through_the_runtime_behind_it() {
        List<AutoCloseable> closing = new ArrayList<>();

        LlmAnswer answer = echoModel(closing).ask(TurnId.of("r1"), SessionId.of("s1"),
                new LlmPrompt(ModelSettings.NONE, "", List.of(), null, List.of(TurnMessage.user("Hi"))), event -> { }, () -> false);

        assertThat(answer.messages()).extracting(TurnMessage::text).containsExactly("gpt-test with secret");
    }

    @Test
    void the_runtime_is_closed_exactly_once_with_what_the_builder_closes() {
        List<AutoCloseable> closing = new ArrayList<>();
        int before = EchoModelBundle.closes.get();

        echoModel(closing);
        new CloseableGroup("the agent loop", closing).close();

        assertThat(closing).hasSize(1);
        assertThat(EchoModelBundle.closes.get()).isEqualTo(before + 1);
    }

    @Test
    void the_key_comes_from_the_environment_unless_given() {
        LlmConfig fromEnvironment = LlmConfig.builder()
                .provider(StandardLlmModelProvider.OPENAI)
                .model("gpt-test")
                .apiKey("${OPENAI_API_KEY}")
                .build();

        assertThat(fromEnvironment.apiKey()).isEqualTo("${OPENAI_API_KEY}");
        assertThat(fromEnvironment.name()).as("one name: the model's").isEqualTo("gpt-test");
    }
}
