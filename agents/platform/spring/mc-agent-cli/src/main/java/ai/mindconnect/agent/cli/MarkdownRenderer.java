package ai.mindconnect.agent.cli;

import java.util.Optional;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Shows an agent's markdown as a terminal can: headings, emphasis, code, lists, quotes and links by
 * style instead of by their marks. It works line by line, because an answer is shown while it is
 * written, and remembers only whether a code block is open. A table stays as it is written. Where the
 * output is not a terminal the text is passed on unchanged, so that a script reads what the model wrote.
 */
final class MarkdownRenderer {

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

    private static final Pattern FENCE = Pattern.compile("^\\s*(```|~~~).*$");
    private static final Pattern HEADING = Pattern.compile("^(#{1,6})\\s+(.*?)\\s*#*\\s*$");
    private static final Pattern RULE = Pattern.compile("^\\s*([-*_])(\\s*\\1){2,}\\s*$");
    private static final Pattern BULLET = Pattern.compile("^(\\s*)[-*+]\\s+(.*)$");
    private static final Pattern QUOTE = Pattern.compile("^\\s*>\\s?(.*)$");
    private static final Pattern CODE_SPAN = Pattern.compile("`([^`]+)`");
    private static final Pattern LINK = Pattern.compile("\\[([^\\]]+)]\\(([^)\\s]+)\\)");
    private static final Pattern STRONG = Pattern.compile("\\*\\*(\\S(?:.*?\\S)?)\\*\\*|__(\\S(?:.*?\\S)?)__");
    private static final Pattern EMPHASIS = Pattern.compile(
            "(?<![\\w*])\\*(\\S(?:[^*]*?\\S)?)\\*(?![\\w*])|(?<![\\w_])_(\\S(?:[^_]*?\\S)?)_(?![\\w_])");

    private final boolean styled;
    private boolean inCodeBlock;

    /** @param styled false where the output is not a terminal: the text then stays as written */
    MarkdownRenderer(boolean styled) {
        this.styled = styled;
    }

    /** A whole line as shown; empty for the line that opens or closes a code block, which is not shown. */
    Optional<String> line(String line) {
        if (!styled) {
            return Optional.of(line);
        }
        if (FENCE.matcher(line).matches()) {
            inCodeBlock = !inCodeBlock;
            return Optional.empty();
        }
        return Optional.of(shown(line));
    }

    /** A line still being written, as far as it can be shown yet; it changes nothing remembered. */
    String draft(String line) {
        if (!styled) {
            return line;
        }
        boolean fenceBegun = !line.isBlank() && line.strip().chars().allMatch(c -> c == '`' || c == '~');
        return fenceBegun || FENCE.matcher(line).matches() ? "" : shown(line);
    }

    /** A whole text of its own, such as a stored answer. */
    String text(String text) {
        return text.lines().map(this::line).flatMap(Optional::stream).collect(Collectors.joining("\n"));
    }

    private String shown(String line) {
        if (inCodeBlock) {
            return "  " + CYAN + line + RESET;
        }
        Matcher heading = HEADING.matcher(line);
        if (heading.matches()) {
            return BOLD + (heading.group(1).length() == 1 ? UNDERLINE : "") + spans(heading.group(2)) + RESET;
        }
        if (RULE.matcher(line).matches()) {
            return GREY + "─".repeat(40) + RESET;
        }
        Matcher bullet = BULLET.matcher(line);
        if (bullet.matches()) {
            return bullet.group(1) + "• " + spans(bullet.group(2));
        }
        Matcher quote = QUOTE.matcher(line);
        if (quote.matches()) {
            return GREY + "│ " + COLOUR_OFF + ITALIC + spans(quote.group(1)) + RESET;
        }
        return spans(line);
    }

    /** The emphasis, code and links inside a line; what stands in a code span is shown as written. */
    private static String spans(String line) {
        StringBuilder shown = new StringBuilder();
        Matcher code = CODE_SPAN.matcher(line);
        int from = 0;
        while (code.find()) {
            shown.append(emphasised(line.substring(from, code.start())))
                    .append(CYAN).append(code.group(1)).append(COLOUR_OFF);
            from = code.end();
        }
        return shown.append(emphasised(line.substring(from))).toString();
    }

    private static String emphasised(String text) {
        String linked = replaced(LINK, text, link -> UNDERLINE + link.group(1) + UNDERLINE_OFF
                + GREY + " (" + link.group(2) + ")" + COLOUR_OFF);
        String strong = replaced(STRONG, linked, match -> BOLD + inner(match) + BOLD_OFF);
        return replaced(EMPHASIS, strong, match -> ITALIC + inner(match) + ITALIC_OFF);
    }

    private static String inner(Matcher match) {
        return match.group(1) != null ? match.group(1) : match.group(2);
    }

    private static String replaced(Pattern pattern, String text, Function<Matcher, String> replacement) {
        return pattern.matcher(text).replaceAll(match -> Matcher.quoteReplacement(replacement.apply((Matcher) match)));
    }
}
