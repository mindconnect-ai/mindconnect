package ai.mindconnect.agent.cli;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class ToolCallReportTest {

    private static String plain(String report) {
        return report.replaceAll("\033\\[[0-9;]*m", "");
    }

    @Test
    void a_call_shows_with_the_first_line_of_what_came_back_and_how_much_follows() {
        assertThat(plain(ToolCallReport.succeeded("read_file(a.txt)", "file a")))
                .isEqualTo("⏺ read_file(a.txt)\n  ⎿ file a");
        assertThat(plain(ToolCallReport.succeeded("bash(ls)", "\na.txt\nb.txt\nc.txt\n")))
                .isEqualTo("⏺ bash(ls)\n  ⎿ a.txt  (+2 lines)");
    }

    @Test
    void a_long_first_line_is_cut_and_no_output_is_said() {
        assertThat(plain(ToolCallReport.succeeded("bash(x)", "y".repeat(150))))
                .isEqualTo("⏺ bash(x)\n  ⎿ " + "y".repeat(100) + "…");
        assertThat(plain(ToolCallReport.succeeded("bash(true)", "  \n"))).isEqualTo("⏺ bash(true)\n  ⎿ (no output)");
        assertThat(plain(ToolCallReport.succeeded("bash(true)", null))).isEqualTo("⏺ bash(true)\n  ⎿ (no output)");
    }

    @Test
    void a_failed_call_shows_its_error_in_red() {
        String report = ToolCallReport.failed("grep", "no pattern");

        assertThat(plain(report)).isEqualTo("⏺ grep\n  ⎿ no pattern");
        assertThat(report).startsWith("\033[31m");
    }
}
