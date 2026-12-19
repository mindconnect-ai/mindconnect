package ai.mindconnect.agent.cli;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.session.view.TurnEventView;

/** A turn as the console without a terminal shows it: the model's text in whole lines, no status. */
class TurnRendererTest {

    @Test
    void the_text_of_each_step_is_a_line_of_its_own_and_ends_with_the_turn() {
        PrintStream out = System.out;
        ByteArrayOutputStream printed = new ByteArrayOutputStream();
        TurnRenderer renderer;
        try (CliConsole console = CliConsole.open()) {
            System.setOut(new PrintStream(printed, true, StandardCharsets.UTF_8));
            renderer = new TurnRenderer(console);
            renderer.show(new TurnEventView.TextDelta("I read a"));
            renderer.show(new TurnEventView.TextDelta(".txt first."));
            renderer.show(new TurnEventView.ToolCallStarted("c1", "read_file", Map.of("path", "a.txt")));
            renderer.show(new TurnEventView.ToolCallResult("c1", "read_file", "file a", Optional.empty()));
            renderer.show(new TurnEventView.AskingLlm());
            renderer.show(new TurnEventView.TextDelta("It says\nfile a"));
            renderer.show(new TurnEventView.Steered("m1", "Stop now."));
            renderer.show(new TurnEventView.TextDelta("Stopped."));
            renderer.finish();
        } finally {
            System.setOut(out);
        }

        assertThat(printed.toString(StandardCharsets.UTF_8))
                .isEqualTo("I read a.txt first.\nIt says\nfile a\n\033[1m> Stop now.\033[0m\nStopped.\n");
        assertThat(renderer.toolCalls()).isEqualTo(1);
    }
}
