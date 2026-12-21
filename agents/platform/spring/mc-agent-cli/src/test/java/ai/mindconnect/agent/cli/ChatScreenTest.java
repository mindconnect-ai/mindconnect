package ai.mindconnect.agent.cli;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.jline.utils.AttributedString;
import org.junit.jupiter.api.Test;

/** The screen as rows of text, for a terminal ten rows high and thirty columns wide. */
class ChatScreenTest {

    private final ChatScreen screen = new ChatScreen();
    private final InputLine input = new InputLine();

    private List<String> rows() {
        return screen.rows(10, 30, input).stream().map(AttributedString::toString).map(String::stripTrailing).toList();
    }

    @Test
    void the_screen_has_a_header_the_conversation_a_status_the_input_and_the_keys_and_fills_every_row() {
        screen.header("mindconnect · planner");
        screen.status("⏳ thinking…");
        screen.prompt("You: ");
        screen.keys("Enter send");
        screen.print("Hello.\nHi there.\n");
        input.insert("And");

        assertThat(rows()).containsExactly(" mindconnect · planner", "Hello.", "Hi there.", "", "", "", "",
                "⏳ thinking…", "You: And", "Enter send");
        assertThat(screen.cursorColumn()).isEqualTo(8);
    }

    @Test
    void the_end_of_a_long_conversation_is_shown_and_a_long_line_takes_the_rows_it_needs() {
        for (int i = 1; i <= 8; i++) {
            screen.print("line " + i + "\n");
        }
        screen.print("a".repeat(30) + "b".repeat(5) + "\n");

        assertThat(rows().subList(1, 7)).containsExactly("line 5", "line 6", "line 7", "line 8", "a".repeat(30), "bbbbb");
    }

    @Test
    void a_line_too_long_for_a_row_is_broken_between_words() {
        screen.print("I read the code first and then edit it in small steps.\n");

        assertThat(rows().subList(1, 3)).containsExactly("I read the code first and then", "edit it in small steps.");
    }

    @Test
    void scrolling_back_shows_earlier_lines_says_how_many_follow_and_stops_at_the_first_line() {
        for (int i = 1; i <= 8; i++) {
            screen.print("line " + i + "\n");
        }
        screen.scroll(1);
        assertThat(rows().subList(1, 8)).containsExactly("line 2", "line 3", "line 4", "line 5", "line 6", "line 7",
                "↓ 1 more lines below · PgDn");

        screen.scroll(100);
        assertThat(rows().get(1)).isEqualTo("line 1");
        screen.scrollToEnd();
        assertThat(rows().get(6)).isEqualTo("line 8");
    }

    @Test
    void text_printed_without_a_line_break_is_shown_and_joined_by_what_follows() {
        screen.print("Agent: ");
        assertThat(rows().get(1)).isEqualTo("Agent:");
        screen.print("done\n");
        assertThat(rows().get(1)).isEqualTo("Agent: done");
    }

    @Test
    void a_list_takes_the_place_of_the_conversation_and_marks_one_option() {
        screen.print("Hello.\n");
        screen.menu("Agents", List.of("planner", "coder"), 1);

        assertThat(rows().subList(1, 6)).containsExactly("", "  Agents", "", "    planner", "  ❯ coder");

        screen.noMenu();
        assertThat(rows().get(1)).isEqualTo("Hello.");
    }

    @Test
    void commands_offered_stand_right_above_the_status_row_and_take_rows_from_the_conversation() {
        screen.print("one\ntwo\nthree\nfour\nfive\nsix\n");
        screen.suggestions(List.of("/model  switch the model", "/mcp    show the servers"), 1);

        assertThat(rows().subList(1, 7)).containsExactly("three", "four", "five", "six",
                "    /model  switch the model", "  ❯ /mcp    show the servers");

        screen.suggestions(List.of(), 0);
        assertThat(rows().subList(1, 7)).containsExactly("one", "two", "three", "four", "five", "six");
    }

    @Test
    void a_line_being_written_shows_after_the_conversation_until_it_is_taken_back() {
        screen.print("Agent:\n");
        screen.draft("I rea");
        assertThat(rows().subList(1, 3)).containsExactly("Agent:", "I rea");

        screen.draft("");
        screen.print("I read.\n");
        assertThat(rows().subList(1, 4)).containsExactly("Agent:", "I read.", "");
    }

    @Test
    void a_list_leaves_the_input_row_empty() {
        screen.prompt("You: ");
        screen.menu("Agents", List.of("planner", "coder"), 0);

        List<String> rows = rows();
        assertThat(rows.get(rows.size() - 2)).isEmpty();
    }

    @Test
    void a_list_longer_than_the_screen_keeps_the_marked_option_in_sight() {
        List<String> many = List.of("a", "b", "c", "d", "e", "f", "g", "h");
        screen.menu("Sessions", many, 7);

        assertThat(rows().subList(4, 7)).containsExactly("    f", "    g", "  ❯ h");
    }

    @Test
    void an_input_line_longer_than_the_row_shows_the_part_around_the_cursor() {
        screen.prompt("You: ");
        input.insert("x".repeat(40) + "end");

        assertThat(rows().get(8)).endsWith("end").hasSize(29);
        assertThat(screen.cursorColumn()).isEqualTo(29);
    }
}
