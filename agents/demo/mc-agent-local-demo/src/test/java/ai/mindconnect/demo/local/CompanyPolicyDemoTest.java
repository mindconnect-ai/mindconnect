package ai.mindconnect.demo.local;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.CopyOnWriteArrayList;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import ai.mindconnect.agent.local.LocalSessionRuntimeBuilder;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.LlmAnswer;
import ai.mindconnect.agent.loop.domain.LlmPrompt;
import ai.mindconnect.agent.loop.domain.PermissionRule;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.Usage;
import ai.mindconnect.agent.loop.port.out.ModelGateway;
import ai.mindconnect.agent.loop.port.out.TurnEventListener;
import ai.mindconnect.agent.plugin.title.SessionTitleGeneratorPlugin;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.port.in.SessionRuntime;
import ai.mindconnect.demo.local.CompanyPolicyDemo.CompanyPolicy;

/**
 * What {@link CompanyPolicyDemo} claims, with a model the test speaks for: the developer's home
 * {@code settings.json} allows {@code bash} and {@code file_write}, and neither a rule given in code nor
 * the company's rule source is loosened by it, since deny and ask beat allow. What tells them apart is
 * the kind of ask: an {@code ask} is satisfied by "allow always", the company's ask every time is not.
 */
@Timeout(30)
class CompanyPolicyDemoTest {

    private static final AgentDefinition CODER = AgentDefinition.of("coder", "Codes.", "You code.")
            .withTools(List.of("file_write", "file_read", "bash"));

    @TempDir
    Path home;

    @TempDir
    Path project;

    @TempDir
    Path company;

    /** Answers each request with the next scripted message and keeps the requests. */
    static final class ScriptedModel implements ModelGateway {

        final List<LlmPrompt> prompts = new CopyOnWriteArrayList<>();
        final Queue<TurnMessage> answers = new ArrayDeque<>();

        @Override
        public synchronized LlmAnswer ask(String requestId, String sessionId, LlmPrompt prompt, TurnEventListener events) {
            prompts.add(prompt);
            return LlmAnswer.of(List.of(answers.remove()), Usage.ZERO);
        }

        @Override
        public void cancel(String requestId) {
        }

        List<String> offered() {
            return prompts.getFirst().tool().stream().map(ToolDefinition::name).toList();
        }
    }

    private static TurnMessage writeNotes(String callId) {
        return TurnMessage.toolCalls(List.of(new ToolCall(callId, "file_write", Map.of("path", "notes.txt", "content", "hello"))));
    }

    private void homeAllowsBashAndFileWrite() throws IOException {
        Files.writeString(home.resolve("settings.json"), """
                {"permissions": {"allow": ["bash", "file_write"]}}""");
    }

    @Test
    void rules_given_in_code_hold_against_the_home_allow_and_an_ask_is_satisfied_by_allow_always() throws IOException {
        homeAllowsBashAndFileWrite();
        ScriptedModel model = new ScriptedModel();
        model.answers.add(writeNotes("c1"));
        model.answers.add(TurnMessage.assistant("Done."));
        model.answers.add(writeNotes("c2"));
        model.answers.add(TurnMessage.assistant("Done again."));
        try (SessionRuntime runtime = new LocalSessionRuntimeBuilder().modelGateway(model).home(home)
                .without(SessionTitleGeneratorPlugin.class)
                .permissionRule(PermissionRule.deny("bash"), PermissionRule.ask("file_write"))
                .build()) {
            Session session = runtime.sessionService().open(SessionSpec.of(CODER).inDirectory(project));

            Turn turn = runtime.start(session.id(), "Write notes.txt.");

            assertThat(model.offered()).contains("file_write").doesNotContain("bash");
            assertThat(turn.waitsForAnswer()).isTrue();
            turn = runtime.resume(turn.id(), InterruptionAnswer.approveAlways(turn.interruptions().getFirst().id()));
            assertThat(project.resolve("notes.txt")).hasContent("hello");

            assertThat(runtime.start(session.id(), "Write it again.").waitsForAnswer()).isFalse();
        }
    }

    @Test
    void the_company_rules_take_bash_away_and_ask_for_file_write_every_time_although_the_home_file_allows_both()
            throws IOException {
        homeAllowsBashAndFileWrite();
        Path companyFile = company.resolve("company-policy.json");
        Files.writeString(companyFile, """
                {"permissions": {"deny": ["bash"], "askEveryTime": ["file_write"]}}""");
        ScriptedModel model = new ScriptedModel();
        model.answers.add(writeNotes("c1"));
        model.answers.add(TurnMessage.assistant("Done."));
        model.answers.add(writeNotes("c2"));
        try (SessionRuntime runtime = new LocalSessionRuntimeBuilder().modelGateway(model).home(home)
                .without(SessionTitleGeneratorPlugin.class)
                .plugin(new CompanyPolicy(companyFile))
                .build()) {
            Session session = runtime.sessionService().open(SessionSpec.of(CODER).inDirectory(project));

            Turn turn = runtime.start(session.id(), "Write notes.txt.");

            assertThat(model.offered()).contains("file_write").doesNotContain("bash");
            assertThat(turn.waitsForAnswer()).isTrue();
            assertThat(turn.interruptions().getFirst().call().toolName()).isEqualTo("file_write");
            assertThat(project.resolve("notes.txt")).doesNotExist();

            // The developer answers "allow always": the call runs, the next one asks again.
            turn = runtime.resume(turn.id(), InterruptionAnswer.approveAlways(turn.interruptions().getFirst().id()));
            assertThat(turn.waitsForAnswer()).isFalse();
            assertThat(project.resolve("notes.txt")).hasContent("hello");

            assertThat(runtime.start(session.id(), "Write it again.").waitsForAnswer()).isTrue();
        }
    }
}
