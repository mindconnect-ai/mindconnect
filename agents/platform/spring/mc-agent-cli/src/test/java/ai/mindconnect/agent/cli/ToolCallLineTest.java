package ai.mindconnect.agent.cli;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.session.view.TurnEventView;

class ToolCallLineTest {

    private final ToolCallLine line = new ToolCallLine();

    @Test
    void a_single_call_shows_what_it_was_called_with() {
        assertThat(line.started(call("c1", "bash", Map.of("command", "ls")))).isEqualTo("⚙ bash(ls)…");
        assertThat(line.ended("c1", "✓ bash")).isEqualTo("✓ bash");
    }

    @Test
    void calls_that_run_at_once_stand_side_by_side_until_each_has_ended() {
        line.started(call("c1", "bash", Map.of("command", "ls")));
        line.started(call("c2", "bash", Map.of("command", "pwd")));

        assertThat(line.started(call("c3", "grep", Map.of()))).isEqualTo("⚙ bash, bash, grep…");
        assertThat(line.ended("c1", "✓ bash")).isEqualTo("✓ bash  ⚙ bash, grep…");
        assertThat(line.ended("c3", "✗ grep: no pattern")).isEqualTo("✗ grep: no pattern  ⚙ bash(pwd)…");
        assertThat(line.ended("c2", "✓ bash")).isEqualTo("✓ bash");
    }

    @Test
    void a_running_call_is_named_as_it_was_started_and_an_unseen_one_by_its_tool() {
        line.started(call("c1", "bash", Map.of("command", "ls")));

        assertThat(line.label("c1", "bash")).isEqualTo("bash(ls)");
        assertThat(line.label("c9", "grep")).isEqualTo("grep");
    }

    private static TurnEventView.ToolCallStarted call(String callId, String toolName, Map<String, Object> arguments) {
        return new TurnEventView.ToolCallStarted(callId, toolName, arguments);
    }
}
