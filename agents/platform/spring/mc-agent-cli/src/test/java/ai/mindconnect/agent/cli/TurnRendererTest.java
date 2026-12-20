package ai.mindconnect.agent.cli;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.session.domain.TurnStatus;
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
                .isEqualTo("I read a.txt first.\n\033[32m⏺ \033[0mread_file(a.txt)\n\033[90m  ⎿ file a\033[0m\n"
                        + "It says\nfile a\n\033[1m> Stop now.\033[0m\nStopped.\n");
        assertThat(renderer.toolCalls()).isEqualTo(1);
    }

    private static String printedBy(TurnEventView... views) {
        PrintStream out = System.out;
        ByteArrayOutputStream printed = new ByteArrayOutputStream();
        try (CliConsole console = CliConsole.open()) {
            System.setOut(new PrintStream(printed, true, StandardCharsets.UTF_8));
            TurnRenderer renderer = new TurnRenderer(console);
            for (TurnEventView view : views) {
                renderer.show(view);
            }
        } finally {
            System.setOut(out);
        }
        return printed.toString(StandardCharsets.UTF_8);
    }

    private static TurnEventView.Done done(String text) {
        return new TurnEventView.Done(TurnStatus.COMPLETED, text, Optional.empty(), Optional.empty());
    }

    @Test
    void the_answer_of_a_model_that_does_not_stream_is_shown_from_the_turns_end() {
        assertThat(printedBy(new TurnEventView.AskingLlm(), new TurnEventView.Thinking("hm"), done("Forty-two.")))
                .isEqualTo("Forty-two.\n");
    }

    @Test
    void a_streamed_answer_is_not_shown_a_second_time_at_the_turns_end() {
        assertThat(printedBy(new TurnEventView.AskingLlm(), new TurnEventView.TextDelta("Forty-two."),
                done("Forty-two."))).isEqualTo("Forty-two.\n");
    }

    @Test
    void text_streamed_before_a_tool_call_does_not_hide_an_answer_that_was_not_streamed() {
        assertThat(printedBy(new TurnEventView.AskingLlm(), new TurnEventView.TextDelta("Let me look."),
                new TurnEventView.ToolCallStarted("c1", "read_file", Map.of()),
                new TurnEventView.ToolCallResult("c1", "read_file", "x", Optional.empty()),
                new TurnEventView.AskingLlm(), done("It says x."))).isEqualTo("Let me look.\n\033[32m⏺ \033[0mread_file\n\033[90m  ⎿ x\033[0m\nIt says x.\n");
    }
}
