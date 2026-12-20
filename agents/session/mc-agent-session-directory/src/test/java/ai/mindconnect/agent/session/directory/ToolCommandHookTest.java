package ai.mindconnect.agent.session.directory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolOutput;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.session.domain.AgentContext;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.ToolInvocation;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.plugin.Ordered;
import ai.mindconnect.plugin.hook.BeforeOutcome;

class ToolCommandHookTest {

    private static final AgentDefinition CODER = AgentDefinition.of("coder", "any");

    @TempDir
    Path home;
    @TempDir
    Path project;

    private final JsonMapperFactory mappers = new JsonMapperFactory(List.of());

    private ToolCommandHook hook(String settings) throws IOException {
        Files.writeString(home.resolve("settings.json"), settings);
        return new ToolCommandHook(home.resolve("settings.json"), mappers::create);
    }

    private ToolInvocation call(String tool, Map<String, Object> arguments) {
        Session session = new Session(SessionId.of("s1"), UserId.of("ada"), Optional.empty(), CODER,
                Map.of(Session.WORKING_DIRECTORY, project.toString()), Instant.EPOCH);
        return new ToolInvocation(new AgentContext(session, CODER, TurnId.random()),
                ToolCall.of("c1", tool, arguments), Optional.empty());
    }

    @Test
    void a_command_that_succeeds_lets_the_call_run_and_has_read_the_call_in_the_working_directory() throws IOException {
        ToolCommandHook hook = hook("""
                {"hooks": {"preToolUse": [{"tool": "bash", "command": "cat > seen.json"}]}}""");
        ToolInvocation invocation = call("bash", Map.of("command", "ls"));

        assertThat(hook.before(invocation)).isEqualTo(BeforeOutcome.proceed(invocation));
        assertThat(Files.readString(project.resolve("seen.json"))).contains("\"event\":\"preToolUse\"")
                .contains("\"tool\":\"bash\"").contains("\"arguments\":{\"command\":\"ls\"}")
                .contains("\"sessionId\":\"s1\"");
    }

    @Test
    void a_command_that_fails_keeps_the_call_from_running_and_tells_the_model_why() throws IOException {
        ToolCommandHook hook = hook("""
                {"hooks": {"preToolUse": [{"tool": "file_*", "command": "echo no edits on Friday; exit 2"}]}}""");

        assertThat(hook.before(call("file_edit", Map.of()))).isEqualTo(BeforeOutcome.stop(ToolOutput.failed(
                "Error: file_edit was not run: the preToolUse hook `echo no edits on Friday; exit 2` failed with"
                        + " exit code 2:\nno edits on Friday")));
    }

    @Test
    void a_hook_is_for_the_tools_it_names_and_one_that_names_none_for_every_tool() throws IOException {
        ToolCommandHook hook = hook("""
                {"hooks": {"preToolUse": [{"tool": "bash", "command": "exit 1"}],
                           "postToolUse": [{"command": "exit 1"}]}}""");
        ToolInvocation grep = call("grep", Map.of());

        assertThat(hook.before(grep)).isEqualTo(BeforeOutcome.proceed(grep));
        assertThat(hook.after(grep, ToolOutput.ok("found"))).isEqualTo(ToolOutput.ok(
                "found\n\n[the postToolUse hook `exit 1` failed with exit code 1]"));
    }

    @Test
    void after_the_call_a_command_reads_the_result_and_one_that_succeeds_leaves_it_as_it_is() throws IOException {
        ToolCommandHook hook = hook("""
                {"hooks": {"postToolUse": [{"tool": "bash", "command": "cat > seen.json"}]}}""");

        assertThat(hook.after(call("bash", Map.of()), ToolOutput.ok("three files"))).isEqualTo(ToolOutput.ok("three files"));
        assertThat(Files.readString(project.resolve("seen.json"))).contains("\"result\":\"three files\"");
    }

    @Test
    void without_hooks_nothing_is_run_and_it_stands_after_the_hooks_that_ask_for_approval() throws IOException {
        ToolCommandHook hook = hook("{\"permissions\": {\"allow\": [\"bash\"]}}");
        ToolInvocation invocation = call("bash", Map.of());

        assertThat(hook.before(invocation)).isEqualTo(BeforeOutcome.proceed(invocation));
        assertThat(hook.after(invocation, ToolOutput.ok("x"))).isEqualTo(ToolOutput.ok("x"));
        assertThat(hook.order()).isEqualTo(Ordered.LAST);
    }

    @Test
    void a_hook_without_a_command_is_an_error_that_names_the_field() throws IOException {
        ToolCommandHook hook = hook("{\"hooks\": {\"preToolUse\": [{\"tool\": \"bash\"}]}}");

        assertThatThrownBy(() -> hook.before(call("bash", Map.of()))).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("'hooks.preToolUse.command' must be a command to run");
    }
}
