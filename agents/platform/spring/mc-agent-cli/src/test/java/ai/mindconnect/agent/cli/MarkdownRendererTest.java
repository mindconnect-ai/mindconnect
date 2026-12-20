package ai.mindconnect.agent.cli;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class MarkdownRendererTest {

    private static final String BOLD = "\033[1m";
    private static final String BOLD_OFF = "\033[22m";
    private static final String ITALIC = "\033[3m";
    private static final String ITALIC_OFF = "\033[23m";
    private static final String UNDERLINE = "\033[4m";
    private static final String UNDERLINE_OFF = "\033[24m";
    private static final String CYAN = "\033[36m";
    private static final String GREY = "\033[90m";
    private static final String COLOUR_OFF = "\033[39m";
    private static final String RESET = "\033[0m";

    private final MarkdownRenderer renderer = new MarkdownRenderer(true);

    private String shown(String line) {
        return renderer.line(line).orElseThrow();
    }

    @Test
    void a_line_without_marks_stays_as_written() {
        assertThat(shown("I read the file first.")).isEqualTo("I read the file first.");
        assertThat(shown("2 * 3 * 4 and snake_case_name stay")).isEqualTo("2 * 3 * 4 and snake_case_name stay");
        assertThat(shown("| a | b |")).isEqualTo("| a | b |");
    }

    @Test
    void emphasis_code_and_links_show_by_style_without_their_marks() {
        assertThat(shown("a **strong** and *soft* word")).isEqualTo(
                "a " + BOLD + "strong" + BOLD_OFF + " and " + ITALIC + "soft" + ITALIC_OFF + " word");
        assertThat(shown("run `mvn test` now")).isEqualTo("run " + CYAN + "mvn test" + COLOUR_OFF + " now");
        assertThat(shown("see [the docs](https://example.org/a)")).isEqualTo("see " + UNDERLINE + "the docs"
                + UNDERLINE_OFF + GREY + " (https://example.org/a)" + COLOUR_OFF);
    }

    @Test
    void what_stands_in_a_code_span_is_shown_as_written() {
        assertThat(shown("use `**kwargs` here")).isEqualTo("use " + CYAN + "**kwargs" + COLOUR_OFF + " here");
    }

    @Test
    void a_heading_a_bullet_a_quote_and_a_rule_lose_their_marks() {
        assertThat(shown("# Plan")).isEqualTo(BOLD + UNDERLINE + "Plan" + RESET);
        assertThat(shown("### Next steps")).isEqualTo(BOLD + "Next steps" + RESET);
        assertThat(shown("  - read `a.txt`")).isEqualTo("  • read " + CYAN + "a.txt" + COLOUR_OFF);
        assertThat(shown("> careful")).isEqualTo(GREY + "│ " + COLOUR_OFF + ITALIC + "careful" + RESET);
        assertThat(shown("---")).isEqualTo(GREY + "─".repeat(40) + RESET);
    }

    @Test
    void a_code_block_shows_its_lines_as_written_and_hides_its_fences() {
        assertThat(renderer.line("```java")).isEmpty();
        assertThat(shown("int a = b * c * d; // **not bold**")).isEqualTo(
                "  " + CYAN + "int a = b * c * d; // **not bold**" + RESET);
        assertThat(renderer.line("```")).isEmpty();
        assertThat(shown("**bold** again")).isEqualTo(BOLD + "bold" + BOLD_OFF + " again");
    }

    @Test
    void a_line_being_written_shows_what_is_known_of_it_and_opens_no_code_block() {
        assertThat(renderer.draft("a **strong** wo")).isEqualTo("a " + BOLD + "strong" + BOLD_OFF + " wo");
        assertThat(renderer.draft("an **unclosed")).isEqualTo("an **unclosed");
        assertThat(renderer.draft("``")).isEmpty();
        assertThat(renderer.draft("```ja")).isEmpty();
        assertThat(shown("still text")).isEqualTo("still text");
    }

    @Test
    void a_whole_text_is_shown_line_by_line() {
        assertThat(renderer.text("# A\n```\nx\n```\n- b")).isEqualTo(
                BOLD + UNDERLINE + "A" + RESET + "\n  " + CYAN + "x" + RESET + "\n• b");
    }

    @Test
    void without_a_terminal_the_text_stays_as_the_model_wrote_it() {
        MarkdownRenderer plain = new MarkdownRenderer(false);

        assertThat(plain.line("```java")).contains("```java");
        assertThat(plain.line("a **strong** word")).contains("a **strong** word");
        assertThat(plain.draft("# Pl")).isEqualTo("# Pl");
    }
}
