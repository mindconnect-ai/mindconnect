package ai.mindconnect.agent.session.builder;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.LlmAnswer;
import ai.mindconnect.agent.loop.domain.LlmPrompt;
import ai.mindconnect.agent.loop.domain.PermissionRule;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.Usage;
import ai.mindconnect.agent.loop.port.out.ModelGateway;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.loop.port.out.TurnEventListener;
import ai.mindconnect.agent.plugin.title.SessionTitleGeneratorPlugin;
import ai.mindconnect.agent.session.domain.SessionHook;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.domain.ToolOffer;
import ai.mindconnect.agent.session.domain.TurnRequest;
import ai.mindconnect.agent.session.port.in.SessionRuntime;
import ai.mindconnect.agent.session.port.in.TurnService;
import ai.mindconnect.plugin.Ordered;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.schema.Schema;
import ai.mindconnect.agent.session.port.in.TurnListener;

/** The runtime finishes the offer after every hook: whatever its order, no plugin brings a denied tool back. */
@Timeout(30)
class DeniedToolOfferTest {

    private final AtomicInteger ran = new AtomicInteger();
    private final Tool clock = Tool.of("clock", "Tells the time.", Schema.object(), arguments -> {
        ran.incrementAndGet();
        return "noon";
    });
    private final List<LlmPrompt> prompts = new CopyOnWriteArrayList<>();
    private final AtomicInteger round = new AtomicInteger();
    private final ModelGateway model = new ModelGateway() {
        @Override
        public LlmAnswer ask(TurnId requestId, SessionId sessionId, LlmPrompt prompt, TurnEventListener events,
                             BooleanSupplier cancelRequested) {
            prompts.add(prompt);
            TurnMessage answer = round.getAndIncrement() == 0
                    ? TurnMessage.toolCalls(List.of(ToolCall.of("c1", "clock", Map.of())))
                    : TurnMessage.assistant("Done.");
            return LlmAnswer.of(List.of(answer), Usage.of(1, 1));
        }

        @Override
        public void cancel(TurnId requestId) {
        }
    };

    @Test
    void a_plugin_that_adds_a_denied_tool_after_every_other_hook_does_not_bring_it_into_the_offer()
            throws InterruptedException {
        AgentDefinition agent = AgentDefinition.builder()
                .name("operator")
                .description("Operates.")
                .instructions("You operate.")
                .model("any")
                .build();
        Plugin lateAdder = Plugin.after(SessionHook.TOOL_OFFER,
                (context, tools) -> ToolOffer.adding(tools, clock.definition()), Ordered.FIRST - 1);
        PluginRegistry registry = new DefaultPluginRegistry();
        try (SessionRuntime runtime = new SessionRuntimeBuilder().registry(registry)
                .tool(clock).agent(agent).modelGateway(model)
                .permissionRule(PermissionRule.deny("clock")).plugin(lateAdder)
                .without(SessionTitleGeneratorPlugin.class).build()) {
            TurnService turns = registry.get(TurnService.class);
            TurnId id = turns.submit(TurnRequest.text(runtime.sessionService().open(SessionSpec.of(agent)).id(), "Go."), TurnListener.NOBODY);
            long deadline = System.currentTimeMillis() + 10_000;
            while (!turns.findTurn(id).orElseThrow().standsStill()) {
                assertThat(System.currentTimeMillis()).as("waited too long").isLessThan(deadline);
                Thread.sleep(10);
            }
        }

        assertThat(prompts.getFirst().tools()).extracting(ToolDefinition::name).doesNotContain("clock");
        assertThat(ran).hasValue(0);
    }
}
