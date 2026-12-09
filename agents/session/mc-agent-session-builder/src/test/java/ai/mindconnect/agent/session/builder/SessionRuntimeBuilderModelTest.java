package ai.mindconnect.agent.session.builder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BooleanSupplier;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.LlmAnswer;
import ai.mindconnect.agent.loop.domain.LlmPrompt;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.port.out.ModelGateway;
import ai.mindconnect.agent.loop.port.out.TurnEventListener;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.port.in.SessionRuntime;
import ai.mindconnect.agent.plugin.title.SessionTitleGeneratorPlugin;
import ai.mindconnect.llm.gateway.port.in.LlmChatGateway;
import ai.mindconnect.llm.model.domain.FinishReason;
import ai.mindconnect.llm.model.domain.LlmChatStreamChunk;

/** The three ways the session runtime is told its model, and how two of them together are refused. */
class SessionRuntimeBuilderModelTest {

    private final List<String> routedTo = new CopyOnWriteArrayList<>();

    /** Notes the config each call names and answers with it. */
    private final LlmChatGateway chatGateway = (request, handler, cancellation, listener) -> {
        routedTo.add(request.configName());
        handler.accept(new LlmChatStreamChunk.TextDelta("answered on " + request.configName()));
        handler.accept(new LlmChatStreamChunk.Done(FinishReason.STOP, 1, 1, 0, 0));
    };

    private final ModelGateway modelGateway = new ModelGateway() {
        @Override
        public LlmAnswer ask(TurnId requestId, SessionId sessionId, LlmPrompt prompt, TurnEventListener events,
                             BooleanSupplier cancelRequested) {
            throw new AssertionError("not asked");
        }

        @Override
        public void cancel(TurnId requestId) {
        }
    };

    @Test
    @Timeout(20)
    void each_agent_runs_on_the_config_it_names_over_the_default() {
        AgentDefinition assistant = AgentDefinition.builder()
                .name("assistant")
                .description("Helps.")
                .instructions("You help.")
                .model("fast")
                .build();
        AgentDefinition expert = AgentDefinition.builder()
                .name("expert")
                .description("Knows more.")
                .instructions("You know.")
                .model("big")
                .build();

        try (SessionRuntime runtime = new SessionRuntimeBuilder().chatGateway(chatGateway).defaultModel("default")
                .without(SessionTitleGeneratorPlugin.class).build()) {
            Session helped = runtime.sessionService().open(SessionSpec.of(UserId.of("ada"), assistant));
            Session advised = runtime.sessionService().open(SessionSpec.of(UserId.of("ada"), expert));

            assertThat(runtime.turnService().ask(helped.id(), "Hi?")).isEqualTo("answered on fast");
            assertThat(runtime.turnService().ask(advised.id(), "Hi?")).isEqualTo("answered on big");
        }
        assertThat(routedTo).containsExactly("fast", "big");
    }

    @Test
    void a_model_given_twice_is_refused_naming_both_ways() {
        SessionRuntimeBuilder builder = new SessionRuntimeBuilder().chatGateway(chatGateway).modelGateway(modelGateway);

        assertThatThrownBy(builder::build).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("chatGateway(LlmChatGateway)")
                .hasMessageContaining("modelGateway(ModelGateway)");
    }

    @Test
    void a_default_model_with_a_model_gateway_of_ones_own_is_refused() {
        SessionRuntimeBuilder builder = new SessionRuntimeBuilder().modelGateway(modelGateway).defaultModel("default");

        assertThatThrownBy(builder::build).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("defaultModel(String)");
    }
}
