package ai.mindconnect.agent.loop.builder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BooleanSupplier;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.adapter.memory.InMemoryTurnJournal;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.LlmAnswer;
import ai.mindconnect.agent.loop.domain.LlmPrompt;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.port.out.AgentResolver;
import ai.mindconnect.agent.loop.port.out.ModelGateway;
import ai.mindconnect.agent.loop.port.out.TurnEventListener;
import ai.mindconnect.llm.gateway.port.in.LlmChatGateway;
import ai.mindconnect.llm.model.domain.FinishReason;
import ai.mindconnect.llm.model.domain.LlmCallEvent;
import ai.mindconnect.llm.model.domain.LlmChatStreamChunk;
import ai.mindconnect.llm.model.domain.LlmMessage;
import ai.mindconnect.llm.model.domain.MessageRole;
import ai.mindconnect.llm.model.domain.ToolCall;

/** The three ways the loop is told its model, and how two of them together are refused. */
class AgentLoopBuilderModelTest {

    private final List<String> routedTo = new CopyOnWriteArrayList<>();

    /**
     * Notes the config each call names. The lead's first call hands a task to the researcher, every
     * other call answers; the tool call's arguments come parsed in the call's report, as from a real model.
     */
    private final LlmChatGateway chatGateway = (request, handler, cancellation, listener) -> {
        routedTo.add(request.configName());
        LlmMessage last = request.messages().getLast();
        boolean leading = request.messages().getFirst().content().startsWith("You lead.");
        if (leading && last.role() == MessageRole.USER) {
            ToolCall call = new ToolCall("c1", "run_agent", Map.of("name", "researcher", "message", "Find it."));
            handler.accept(new LlmChatStreamChunk.ToolCallDelta(0, "c1", "run_agent", null));
            listener.onCall(new LlmCallEvent(Instant.now(), 0, request.configName(), "m", 1, 1, 0, 0, "tool_calls", "{}",
                    List.of(), new LlmCallEvent.ResponseSummary(null, List.of(call)), null, null));
            handler.accept(new LlmChatStreamChunk.Done(FinishReason.TOOL_CALLS, 1, 1, 0, 0));
            return;
        }
        handler.accept(new LlmChatStreamChunk.TextDelta("answered on " + request.configName()));
        handler.accept(new LlmChatStreamChunk.Done(FinishReason.STOP, 1, 1, 0, 0));
    };

    private final ModelGateway modelGateway = new ModelGateway() {
        @Override
        public LlmAnswer ask(TurnId requestId, SessionId sessionId, LlmPrompt prompt,
                             TurnEventListener events, BooleanSupplier cancelRequested) {
            throw new AssertionError("not asked");
        }

        @Override
        public void cancel(TurnId requestId) {
        }
    };

    @Test
    void an_agent_runs_on_its_model_and_its_sub_agent_on_its_own() {
        AgentDefinition lead = AgentDefinition.builder()
                .name("lead")
                .description("Leads.")
                .instructions("You lead.")
                .model("fast")
                .subAgents(List.of("researcher"))
                .build();
        AgentDefinition researcher = AgentDefinition.builder()
                .name("researcher")
                .description("Looks things up.")
                .instructions("You research.")
                .model("big")
                .build();

        String answer = new AgentLoopBuilder()
                .chatGateway(chatGateway)
                .defaultModel("default")
                .turnAgent(lead)
                .agentResolver(AgentResolver.of(researcher))
                .build()
                .ask(new InMemoryTurnJournal(), "Go.");

        assertThat(routedTo).containsExactly("fast", "big", "fast");
        assertThat(answer).isEqualTo("answered on fast");
    }

    @Test
    void a_loop_without_an_agent_runs_on_the_default_config() {
        String answer = new AgentLoopBuilder()
                .chatGateway(chatGateway)
                .defaultModel("default")
                .instructions("You answer.")
                .build()
                .ask(new InMemoryTurnJournal(), "Go.");

        assertThat(routedTo).containsExactly("default");
        assertThat(answer).isEqualTo("answered on default");
    }

    @Test
    void a_model_given_twice_is_refused_naming_both_ways() {
        AgentLoopBuilder builder = new AgentLoopBuilder().chatGateway(chatGateway).modelGateway(modelGateway)
                .instructions("Go.");

        assertThatThrownBy(builder::build).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("chatGateway(LlmChatGateway)")
                .hasMessageContaining("modelGateway(ModelGateway)");
    }

    @Test
    void a_default_model_with_a_model_gateway_of_ones_own_is_refused() {
        AgentLoopBuilder builder = new AgentLoopBuilder().modelGateway(modelGateway).defaultModel("fast")
                .instructions("Go.");

        assertThatThrownBy(builder::build).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("defaultModel(String)");
    }
}
