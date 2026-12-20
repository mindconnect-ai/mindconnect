package ai.mindconnect.agent.cli;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

class InputLineTest {

    private final InputLine line = new InputLine();

    private List<String> offered(String typed) {
        line.set(typed);
        return line.matching(List.of("/model", "/mcp", "/messages", "/message"));
    }

    @Test
    void typing_goes_in_at_the_cursor_and_backspace_takes_what_stands_before_it() {
        line.insert("helo");
        line.left();
        line.insert("l");
        assertThat(line.text()).isEqualTo("hello");
        assertThat(line.cursor()).isEqualTo(4);

        line.end();
        line.backspace();
        line.home();
        line.delete();
        assertThat(line.text()).isEqualTo("ell");
    }

    @Test
    void a_character_of_two_code_units_is_stepped_over_and_removed_whole() {
        line.insert("a😀");
        line.left();
        assertThat(line.cursor()).isEqualTo(1);
        line.right();
        line.backspace();
        assertThat(line.text()).isEqualTo("a");
    }

    @Test
    void the_word_before_the_cursor_is_removed_with_the_spaces_after_it() {
        line.insert("git status  ");
        line.killWord();
        assertThat(line.text()).isEqualTo("git ");
    }

    @Test
    void an_entered_line_is_remembered_and_the_line_being_typed_comes_back_after_looking_at_it() {
        line.insert("first");
        assertThat(line.take()).isEqualTo("first");
        line.insert("second");
        line.take();
        line.insert("typing");

        line.older();
        assertThat(line.text()).isEqualTo("second");
        line.older();
        line.older();
        assertThat(line.text()).isEqualTo("first");
        line.newer();
        line.newer();
        assertThat(line.text()).isEqualTo("typing");
    }

    @Test
    void the_commands_that_start_as_typed_are_offered_in_their_order() {
        assertThat(offered("/mo")).containsExactly("/model");
        assertThat(offered("/me")).containsExactly("/messages", "/message");
        assertThat(offered("/")).hasSize(4);
        assertThat(offered("/x")).isEmpty();
    }

    @Test
    void a_message_and_a_commands_argument_are_offered_nothing() {
        assertThat(offered("mo")).isEmpty();
        assertThat(offered("")).isEmpty();
        assertThat(offered("/cd /m")).isEmpty();
        assertThat(offered("look at /m")).isEmpty();
    }
}
