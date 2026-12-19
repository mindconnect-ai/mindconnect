package ai.mindconnect.agent.cli;

import ai.mindconnect.agent.tools.builtin.FileEditTool;
import ai.mindconnect.agent.tools.builtin.FileWriteTool;
import ai.mindconnect.agent.tools.builtin.ToolPaths;
import ai.mindconnect.agent.tools.builtin.UnifiedDiff;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Shows the person deciding on the approval of a {@code file_write} or {@code file_edit} call what
 * it would change: the file as it is against the file as the call would leave it, as a coloured
 * unified diff, instead of the call's arguments with the whole text in one line. The change is
 * worked out from the arguments and the file as it is now. The edit tool forgives whitespace
 * differences in the passage it looks for; a passage not in the file as written is shown on its own,
 * replaced, without the file around it.
 */
final class FileChangeRenderer {

    private static final String RED = "\033[31m";
    private static final String GREEN = "\033[32m";
    private static final String CYAN = "\033[36m";
    private static final String GREY = "\033[90m";
    private static final String RESET = "\033[0m";
    /** More lines than fit on a screen are cut: the change is approved by its gist, not read in full. */
    private static final int MAX_LINES = 60;

    private final Path workingDir;

    FileChangeRenderer(Path workingDir) {
        this.workingDir = workingDir;
    }

    /** The change the call would make, as lines to print; empty for another tool or a file that cannot be read. */
    Optional<String> render(String toolName, Map<String, Object> arguments) {
        boolean write = FileWriteTool.NAME.equals(toolName);
        if (!write && !FileEditTool.NAME.equals(toolName)) {
            return Optional.empty();
        }
        String raw = ToolPaths.firstString(arguments, ToolPaths.PATH_ALIASES);
        if (raw == null) {
            return Optional.empty();
        }
        String shown = ToolPaths.normalise(raw, workingDir);
        Path file = workingDir.resolve(shown);
        Optional<String> current;
        try {
            current = Files.isRegularFile(file)
                    ? Optional.of(lf(Files.readString(file, StandardCharsets.UTF_8))) : Optional.empty();
        } catch (IOException e) {
            return Optional.empty();    // not UTF-8 text, or not readable: the arguments are shown instead
        }
        if (write) {
            String content = lf(Optional.ofNullable(ToolPaths.firstString(arguments, ToolPaths.CONTENT_ALIASES)).orElse(""));
            return Optional.of(coloured(shown + (current.isEmpty() ? " (new file)" : ""),
                    UnifiedDiff.between(shown, current.orElse(""), content)));
        }
        String passage = lf(String.valueOf(arguments.getOrDefault("old_string", "")));
        String replacement = lf(String.valueOf(arguments.getOrDefault("new_string", "")));
        if (current.isEmpty() || passage.isEmpty() || !current.get().contains(passage)) {
            return Optional.of(coloured(shown + " (the passage as the call gives it)",
                    UnifiedDiff.between(shown, passage, replacement)));
        }
        boolean everywhere = Boolean.parseBoolean(String.valueOf(arguments.getOrDefault("replace_all", "false")));
        return Optional.of(coloured(shown, UnifiedDiff.between(shown, current.get(),
                replaced(current.get(), passage, replacement, everywhere))));
    }

    private static String replaced(String text, String passage, String replacement, boolean everywhere) {
        if (everywhere) {
            return text.replace(passage, replacement);
        }
        int at = text.indexOf(passage);
        return text.substring(0, at) + replacement + text.substring(at + passage.length());
    }

    /** The diff under a title line, its own two header lines left out, each line in the colour of what it does. */
    private static String coloured(String title, String diff) {
        List<String> lines = diff.lines().skip(2).toList();
        StringBuilder out = new StringBuilder("  ").append(title);
        if (lines.isEmpty()) {
            return out.append(GREY).append("  (no change)").append(RESET).toString();
        }
        for (String line : lines.subList(0, Math.min(lines.size(), MAX_LINES))) {
            String colour = line.startsWith("@@") ? CYAN : line.startsWith("+") ? GREEN
                    : line.startsWith("-") ? RED : line.startsWith("(") ? GREY : "";
            out.append("\n  ").append(colour).append(line).append(colour.isEmpty() ? "" : RESET);
        }
        if (lines.size() > MAX_LINES) {
            out.append("\n  ").append(GREY).append("… ").append(lines.size() - MAX_LINES).append(" more lines").append(RESET);
        }
        return out.toString();
    }

    private static String lf(String text) {
        return text.replace("\r\n", "\n");
    }
}
