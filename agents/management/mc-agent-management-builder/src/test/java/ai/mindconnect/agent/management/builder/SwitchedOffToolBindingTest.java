package ai.mindconnect.agent.management.builder;

import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.domain.TurnRequest;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.LlmAnswer;
import ai.mindconnect.agent.loop.domain.LlmPrompt;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.Usage;
import ai.mindconnect.agent.loop.port.out.ModelGateway;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.loop.port.out.TurnEventListener;
import ai.mindconnect.agent.plugin.title.SessionTitleGeneratorPlugin;
import ai.mindconnect.agent.plugin.toolregistry.ToolRegistryPlugin;
import ai.mindconnect.agent.session.builder.SessionRuntimeBuilder;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.port.in.SessionRuntime;
import ai.mindconnect.agent.tool.port.out.ToolFactory;
import ai.mindconnect.agent.tool.service.ForwardingToolRegistry;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.schema.Schema;

/**
 * Where a tool registry decides which tools there are, a binding whose tool the installation switched
 * off, or that no source provides at all, leaves the tool out of the offer: the agent's turn runs with
 * the tools there are, whatever the binding says about its tool.
 */
@Timeout(30)
class SwitchedOffToolBindingTest {

    /** A binding that shapes its tool: description, fixed parameter, approval, result size. */
    private static ToolBinding shaping(String name) {
        return ToolBinding.of(name).withDescription("Runs it.").withFixedParameter("timeout", 5)
                .withNeedsApproval(true).withMaxResultChars(1000);
    }

    /** {@code bash} is the classpath's own, as in an installation. */
    private static final AgentDefinition CHAT = AgentDefinition.of("default-chat", "any")
            .withDescription("Chats.")
            .withInstructions("You chat.")
            .withToolBindings(ToolBinding.of("lookup"), shaping("bash"));

    private final List<LlmPrompt> prompts = new CopyOnWriteArrayList<>();
    /** What the model answers first, before it answers "Done.". */
    private final java.util.Queue<TurnMessage> script = new java.util.concurrent.ConcurrentLinkedQueue<>();
    private final Tool lookup = Tool.of("lookup", "Looks up.", Schema.object(), arguments -> "found");

    @Test
    void a_binding_with_settings_to_a_tool_the_installation_disabled_leaves_it_out_and_the_turn_runs() {
        PluginRegistry registry = registry(lookup);
        registry.set(ToolRegistryPlugin.DISABLED, "bash");

        Turn turn = oneTurn(registry, CHAT);

        assertThat(turn.failure()).isEmpty();
        assertThat(offered()).contains("lookup").doesNotContain("bash");
    }

    @Test
    void a_binding_with_settings_to_a_tool_a_switched_off_extension_hides_leaves_it_out_and_the_turn_runs() {
        PluginRegistry registry = registry(lookup);
        // What a switched-off extension does: a layer over the registry hides its tools.
        registry.contribute(ToolRegistryPlugin.Layer.class, toolRegistry -> new ForwardingToolRegistry(toolRegistry) {
            @Override
            protected Predicate<String> hidden() {
                return "bash"::equals;
            }
        });

        Turn turn = oneTurn(registry, CHAT);

        assertThat(turn.failure()).isEmpty();
        assertThat(offered()).contains("lookup").doesNotContain("bash");
    }

    @Test
    void a_binding_with_settings_to_a_tool_no_module_provides_leaves_it_out_and_the_turn_runs() {
        AgentDefinition assistant = AgentDefinition.of("assistant", "any")
                .withDescription("Mails.")
                .withInstructions("You mail.")
                .withToolBindings(ToolBinding.of("lookup"), shaping("mail_send"), ToolBinding.of("calendar_list"));

        Turn turn = oneTurn(registry(lookup), assistant);

        assertThat(turn.failure()).isEmpty();
        assertThat(offered()).containsExactly("lookup");
    }

    @Test
    void every_turn_of_the_agent_runs_not_only_the_first() {
        PluginRegistry registry = registry(lookup);
        registry.set(ToolRegistryPlugin.DISABLED, "bash");
        try (SessionRuntime runtime = runtime(registry, CHAT)) {
            Session session = runtime.sessionService().createSession(SessionSpec.of(CHAT));

            assertThat(runtime.turnService().run(TurnRequest.text(session.id(), "Hello.")).failure()).isEmpty();
            assertThat(runtime.turnService().run(TurnRequest.text(session.id(), "Again.")).failure()).isEmpty();
        }
    }

    @Test
    void a_call_in_the_history_of_a_tool_that_was_renamed_since_leaves_the_next_turns_running() {
        AgentDefinition analyst = AgentDefinition.of("document-analyst", "any")
                .withDescription("Reads.")
                .withInstructions("You read.")
                .withToolBindings(ToolBinding.of("lookup"), ToolBinding.of("read_document"));
        script.add(TurnMessage.toolCalls(List.of(ToolCall.of("c1", "read_document", java.util.Map.of("path", "a.pdf")))));
        try (SessionRuntime runtime = runtime(registry(lookup), analyst)) {
            Session session = runtime.sessionService().createSession(SessionSpec.of(analyst));

            assertThat(runtime.turnService().run(TurnRequest.text(session.id(), "Read it.")).failure()).isEmpty();
            Turn next = runtime.turnService().run(TurnRequest.text(session.id(), "And now?"));

            assertThat(next.failure()).isEmpty();
            assertThat(next.outcome().orElseThrow().text()).isEqualTo("Done.");
            assertThat(prompts.getLast().history()).anySatisfy(message -> assertThat(message.toolCalls())
                    .extracting(ToolCall::toolName).containsExactly("read_document"));
        }
    }

    private static PluginRegistry registry(Tool... tools) {
        PluginRegistry registry = new DefaultPluginRegistry();
        for (Tool tool : tools) {
            registry.contribute(ToolFactory.class, ToolFactory.of(tool));
        }
        return registry;
    }

    private Turn oneTurn(PluginRegistry registry, AgentDefinition agent) {
        try (SessionRuntime runtime = runtime(registry, agent)) {
            Session session = runtime.sessionService().createSession(SessionSpec.of(agent));
            return runtime.turnService().run(TurnRequest.text(session.id(), "Hello."));
        }
    }

    private SessionRuntime runtime(PluginRegistry registry, AgentDefinition agent) {
        return new SessionRuntimeBuilder().registry(registry).modelGateway(new AnsweringModel())
                .plugin(new ToolRegistryPlugin())
                .without(SessionTitleGeneratorPlugin.class).agent(agent).build();
    }

    private List<String> offered() {
        return prompts.getFirst().tools().stream().map(ToolDefinition::name).toList();
    }

    /** Answers at once; keeps what it was offered. */
    private final class AnsweringModel implements ModelGateway {
        @Override
        public LlmAnswer ask(TurnId requestId, SessionId sessionId, LlmPrompt prompt, TurnEventListener events,
                             BooleanSupplier cancelRequested) {
            prompts.add(prompt);
            TurnMessage scripted = script.poll();
            return LlmAnswer.of(List.of(scripted == null ? TurnMessage.assistant("Done.") : scripted), Usage.of(1, 1));
        }

        @Override
        public void cancel(TurnId requestId) {
        }
    }
}
