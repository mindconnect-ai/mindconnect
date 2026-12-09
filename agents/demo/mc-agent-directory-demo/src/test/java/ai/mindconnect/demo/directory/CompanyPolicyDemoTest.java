package ai.mindconnect.demo.directory;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import ai.mindconnect.agent.loop.adapter.scripted.ScriptedModel;
import ai.mindconnect.agent.session.directory.builder.DirectorySessionRuntimeBuilder;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.PermissionRule;
import ai.mindconnect.agent.plugin.title.SessionTitleGeneratorPlugin;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnRequest;
import ai.mindconnect.agent.session.port.in.SessionRuntime;

/**
 * What {@link CompanyPolicyDemo} claims, with a model the test speaks for: the developer's home
 * {@code settings.json} allows {@code bash} and {@code file_write}, and neither a rule given in code nor
 * the company's rule source is loosened by it, since deny and ask beat allow. What tells them apart is
 * the kind of ask: an {@code ask} is satisfied by "allow always", the company's ask every time is not.
 */
@Timeout(30)
class CompanyPolicyDemoTest {

    private static final AgentDefinition CODER = AgentDefinition.builder()
            .name("coder")
            .description("Codes.")
            .instructions("You code.")
            .model("any")
            .tools("file_write", "file_read", "bash")
            .build();

    @TempDir
    Path home;

    @TempDir
    Path project;

    @TempDir
    Path company;

    private static final Map<String, Object> NOTES = Map.of("path", "notes.txt", "content", "hello");

    private void homeAllowsBashAndFileWrite() throws IOException {
        Files.writeString(home.resolve("settings.json"), """
                {"permissions": {"allow": ["bash", "file_write"]}}""");
    }

    @Test
    void rules_given_in_code_hold_against_the_home_allow_and_an_ask_asks_at_every_call() throws IOException {
        homeAllowsBashAndFileWrite();
        ScriptedModel model = new ScriptedModel()
                .callTool("c1", "file_write", NOTES).answer("Done.")
                .callTool("c2", "file_write", NOTES).answer("Done again.");
        try (SessionRuntime runtime = new DirectorySessionRuntimeBuilder().modelGateway(model).home(home)
                .without(SessionTitleGeneratorPlugin.class)
                .permissionRule(PermissionRule.deny("bash"), PermissionRule.ask("file_write"))
                .build()) {
            Session session = runtime.sessionService().open(SessionSpec.of(CODER).inDirectory(project));

            Turn turn = runtime.turnService().run(TurnRequest.text(session.id(), "Write notes.txt."));

            assertThat(model.requests().getFirst().toolNames()).contains("file_write").doesNotContain("bash");
            assertThat(turn.waitsForAnswer()).isTrue();
            turn = runtime.turnService().resume(turn.id(), InterruptionAnswer.approveForSession(turn.interruptions().getFirst().id()));
            assertThat(project.resolve("notes.txt")).hasContent("hello");

            assertThat(runtime.turnService().run(TurnRequest.text(session.id(), "Write it again.")).waitsForAnswer())
                    .as("an approval for the session does not count for an ask rule").isTrue();
        }
    }

    @Test
    void the_company_rules_take_bash_away_and_ask_for_file_write_every_time_although_the_home_file_allows_both()
            throws IOException {
        homeAllowsBashAndFileWrite();
        Path companyFile = company.resolve("company-policy.json");
        Files.writeString(companyFile, """
                {"permissions": {"deny": ["bash"], "askEveryTime": ["file_write"]}}""");
        ScriptedModel model = new ScriptedModel()
                .callTool("c1", "file_write", NOTES).answer("Done.")
                .callTool("c2", "file_write", NOTES);
        try (SessionRuntime runtime = new DirectorySessionRuntimeBuilder().modelGateway(model).home(home)
                .without(SessionTitleGeneratorPlugin.class)
                .plugin(CompanyPolicyDemo.companyPolicy(companyFile))
                .build()) {
            Session session = runtime.sessionService().open(SessionSpec.of(CODER).inDirectory(project));

            Turn turn = runtime.turnService().run(TurnRequest.text(session.id(), "Write notes.txt."));

            assertThat(model.requests().getFirst().toolNames()).contains("file_write").doesNotContain("bash");
            assertThat(turn.waitsForAnswer()).isTrue();
            assertThat(turn.interruptions().getFirst().call().toolName()).isEqualTo("file_write");
            assertThat(project.resolve("notes.txt")).doesNotExist();

            // The developer answers "allow always": the call runs, the next one asks again.
            turn = runtime.turnService().resume(turn.id(), InterruptionAnswer.approveForSession(turn.interruptions().getFirst().id()));
            assertThat(turn.waitsForAnswer()).isFalse();
            assertThat(project.resolve("notes.txt")).hasContent("hello");

            assertThat(runtime.turnService().run(TurnRequest.text(session.id(), "Write it again.")).waitsForAnswer()).isTrue();
        }
    }
}
