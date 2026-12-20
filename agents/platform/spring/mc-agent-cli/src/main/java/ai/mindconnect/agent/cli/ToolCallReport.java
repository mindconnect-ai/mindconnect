package ai.mindconnect.agent.cli;

/**
 * What a finished tool call leaves in the conversation: the call, and under it the gist of what came
 * back. The whole result is the model's to read; a person needs to see that the call happened and
 * roughly how it went, and reads the rest with /tool-calls.
 */
final class ToolCallReport {

    private static final String GREEN = "\033[32m";
    private static final String RED = "\033[31m";
    private static final String GREY = "\033[90m";
    private static final String RESET = "\033[0m";
    private static final int GIST_LENGTH = 100;

    private ToolCallReport() {
    }

    /** @param label the call as {@link ToolCallLine#label} names it */
    static String succeeded(String label, String result) {
        return GREEN + "⏺ " + RESET + label + "\n" + GREY + "  ⎿ " + gist(result) + RESET;
    }

    static String failed(String label, String error) {
        return RED + "⏺ " + RESET + label + "\n" + RED + "  ⎿ " + gist(error) + RESET;
    }

    /** The first line that says something, cut to what fits a row, and how many lines follow it. */
    private static String gist(String result) {
        String[] lines = result == null ? new String[0] : result.strip().split("\\R");
        if (lines.length == 0 || lines[0].isBlank()) {
            return "(no output)";
        }
        String first = lines[0].length() <= GIST_LENGTH ? lines[0] : lines[0].substring(0, GIST_LENGTH) + "…";
        return lines.length == 1 ? first : first + "  (+" + (lines.length - 1) + " lines)";
    }
}
