package ai.mindconnect.agent.session.directory.builder;

import ai.mindconnect.agent.session.domain.TurnRequest;
import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BooleanSupplier;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.LlmAnswer;
import ai.mindconnect.agent.loop.domain.LlmPrompt;
import ai.mindconnect.agent.loop.domain.PermissionRule;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.Usage;
import ai.mindconnect.agent.loop.port.out.ModelGateway;
import ai.mindconnect.agent.loop.port.out.TurnEventListener;
import ai.mindconnect.agent.plugin.title.SessionTitleGeneratorPlugin;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.port.in.SessionRuntime;
import ai.mindconnect.agent.session.port.out.PermissionRuleSource;
import ai.mindconnect.plugin.Ordered;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * The rules of every source against the home's {@code settings.json}, which allows {@code bash} and
 * {@code file_write}: of the rules that cover a tool the strongest holds, whatever the order of the sources;
 * an ask asks at every call, and an approval for the session is kept with the session.
 */
@Timeout(20)
class PermissionRuleOfEverySourceTest {

    private static final AgentDefinition CODER = AgentDefinition.builder()
            .name("coder")
            .description("Codes.")
            .instructions("You code.")
            .model("any")
            .tools(List.of("file_write", "bash"))
            .build();

    @TempDir
    Path home;
    @TempDir
    Path project;

    /** Answers each request with the next scripted message and keeps the requests. */
    private static final class ScriptedModel implements ModelGateway {

        final List<LlmPrompt> prompts = new CopyOnWriteArrayList<>();
        final Queue<TurnMessage> answers = new ArrayDeque<>();

        @Override
        public synchronized LlmAnswer ask(TurnId requestId, SessionId sessionId, LlmPrompt prompt, TurnEventListener events,
                                          BooleanSupplier cancelRequested) {
            prompts.add(prompt);
            return LlmAnswer.of(List.of(answers.remove()), Usage.ZERO);
        }

        @Override
        public void cancel(TurnId requestId) {
        }

        List<String> offered() {
            return prompts.getFirst().tools().stream().map(ToolDefinition::name).toList();
        }
    }

    private static Plugin source(int order, PermissionRule... rules) {
        return new Plugin() {
            @Override
            public String name() {
                return "rules at " + order;
            }

            @Override
            public void install(PluginRegistry registry) {
                registry.contribute(PermissionRuleSource.class, session -> List.of(rules), order);
            }
        };
    }

    private static TurnMessage writeNotes(String callId) {
        return TurnMessage.toolCalls(List.of(ToolCall.of(callId, "file_write", Map.of("path", "notes.txt", "content", "hello"))));
    }

    private static final String HOME_ALLOWS_BOTH = """
            {"permissions": {"allow": ["bash", "file_write"]}}""";

    private SessionRuntime runtime(ScriptedModel model, Plugin source) throws IOException {
        Files.writeString(home.resolve("settings.json"), HOME_ALLOWS_BOTH);
        return new DirectorySessionRuntimeBuilder().modelGateway(model).home(home)
                .without(SessionTitleGeneratorPlugin.class).plugin(source).build();
    }

    @Test
    void a_deny_holds_against_the_homes_allow_whatever_the_order_of_its_source() throws IOException {
        for (int order : new int[] {Ordered.FIRST, Ordered.DEFAULT, Ordered.LAST}) {
            ScriptedModel model = new ScriptedModel();
            model.answers.add(TurnMessage.assistant("Done."));
            try (SessionRuntime runtime = runtime(model, source(order, PermissionRule.deny("bash")))) {
                Session session = runtime.sessionService().open(SessionSpec.of(CODER).inDirectory(project));

                runtime.turnService().ask(session.id(), "Hello?");

                assertThat(model.offered()).as("source at %d", order).contains("file_write").doesNotContain("bash");
            }
        }
    }

    @Test
    void a_binding_that_asks_beats_the_homes_allow_and_an_approval_for_the_session_holds() throws IOException {
        ScriptedModel model = new ScriptedModel();
        model.answers.add(writeNotes("c1"));
        model.answers.add(TurnMessage.assistant("Done."));
        model.answers.add(writeNotes("c2"));
        model.answers.add(TurnMessage.assistant("Done again."));
        AgentDefinition careful = CODER.toBuilder().toolBindings(ToolBinding.of("file_write").withNeedsApproval(true),
                ToolBinding.of("bash")).build();
        try (SessionRuntime runtime = runtime(model, source(Ordered.DEFAULT))) {
            Session session = runtime.sessionService().open(SessionSpec.of(careful).inDirectory(project));

            Turn turn = runtime.turnService().run(TurnRequest.text(session.id(), "Write notes.txt."));
            assertThat(turn.waitsForAnswer()).as("the home's allow does not lift the binding's approval").isTrue();
            runtime.turnService().resume(turn.id(), InterruptionAnswer.approveForSession(turn.interruptions().getFirst().id()));

            assertThat(runtime.turnService().run(TurnRequest.text(session.id(), "Write it again.")).waitsForAnswer()).isFalse();
            assertThat(home.resolve("settings.json")).as("kept with the session, not in the file")
                    .hasContent(HOME_ALLOWS_BOTH);
        }
    }

    @Test
    void an_ask_is_not_satisfied_by_the_homes_allow_and_asks_again_after_an_approval_for_the_session() throws IOException {
        ScriptedModel model = new ScriptedModel();
        model.answers.add(writeNotes("c1"));
        model.answers.add(TurnMessage.assistant("Done."));
        model.answers.add(writeNotes("c2"));
        try (SessionRuntime runtime = runtime(model, source(Ordered.DEFAULT, PermissionRule.ask("file_write")))) {
            Session session = runtime.sessionService().open(SessionSpec.of(CODER).inDirectory(project));

            Turn turn = runtime.turnService().run(TurnRequest.text(session.id(), "Write notes.txt."));
            assertThat(turn.waitsForAnswer()).isTrue();
            assertThat(turn.interruptions().getFirst().call().toolName()).isEqualTo("file_write");

            turn = runtime.turnService().resume(turn.id(), InterruptionAnswer.approveForSession(turn.interruptions().getFirst().id()));
            assertThat(turn.waitsForAnswer()).isFalse();
            assertThat(project.resolve("notes.txt")).hasContent("hello");

            assertThat(runtime.turnService().run(TurnRequest.text(session.id(), "Write it again.")).waitsForAnswer()).isTrue();
            assertThat(home.resolve("settings.json")).hasContent(HOME_ALLOWS_BOTH);
        }
    }

    @Test
    void a_deny_beats_asking_every_time_wherever_it_stands() throws IOException {
        ScriptedModel model = new ScriptedModel();
        model.answers.add(TurnMessage.assistant("Done."));
        try (SessionRuntime runtime = runtime(model, source(Ordered.DEFAULT,
                PermissionRule.ask("bash"), PermissionRule.deny("bash")))) {
            Session session = runtime.sessionService().open(SessionSpec.of(CODER).inDirectory(project));

            runtime.turnService().ask(session.id(), "Hello?");

            assertThat(model.offered()).doesNotContain("bash");
        }
    }
}
