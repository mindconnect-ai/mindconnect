package ai.mindconnect.agent.chat.ui.component;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Markdown the chat did not write itself — an agent's answer, its thoughts, a tool's output, what the
 * user typed — made safe for the renderer, which passes raw HTML through: every {@code <} that could open
 * a tag outside code becomes {@code &lt;}.
 */
public final class MarkdownText {

    private MarkdownText() {}

    private static final Pattern FENCE_OPEN = Pattern.compile("^ {0,3}(`{3,}|~{3,})(.*)$");

    private static final Pattern BLOCK_START = Pattern.compile("^ {0,3}(#{1,6}(\\s|$)|>|[-+*](\\s|$)|\\d{1,9}[.)](\\s|$))");

    private static final Pattern WHOLE_LINE_BLOCK = Pattern.compile(
            "^ {0,3}(#{1,6}(\\s.*)?|([-*_])( *\\3){2,} *|=+ *|-+ *)$");

    private static final Pattern TABLE_DELIMITER = Pattern.compile(
            "^ {0,3}\\|?( *:?-+:? *\\|)* *:?-+:? *\\|? *$");

    private static final Pattern AUTOLINK = Pattern.compile("<(?:https?://|mailto:)[^\\s<>]*>");

    public static String safe(String markdown) {
        if (markdown == null || markdown.indexOf('<') < 0) return markdown;
        StringBuilder out = new StringBuilder(markdown.length() + 16);
        StringBuilder paragraph = new StringBuilder();
        boolean table = false;
        Pattern closing = null;
        int start = 0;
        while (start <= markdown.length()) {
            int end = markdown.indexOf('\n', start);
            boolean last = end < 0;
            String line = markdown.substring(start, last ? markdown.length() : end);
            String bare = line.endsWith("\r") ? line.substring(0, line.length() - 1) : line;
            if (closing == null) {
                Matcher m = FENCE_OPEN.matcher(bare);
                if (m.matches() && !(m.group(1).charAt(0) == '`' && m.group(2).indexOf('`') >= 0)) {
                    flush(paragraph, out);
                    table = false;
                    closing = closingFence(m.group(1));
                    out.append(line);
                    if (!last) out.append('\n');
                } else if (table && !bare.isBlank() && !BLOCK_START.matcher(bare).find()) {
                    out.append(escapeCells(line));
                    if (!last) out.append('\n');
                } else if (!paragraph.isEmpty() && bare.indexOf('|') >= 0 && TABLE_DELIMITER.matcher(bare).matches()) {
                    String header = lastLine(paragraph);
                    flush(paragraph, out);
                    table = true;
                    out.append(escapeCells(header)).append(escapeCells(line));
                    if (!last) out.append('\n');
                } else {
                    table = false;
                    if (bare.isBlank() || BLOCK_START.matcher(bare).find()) {
                        flush(paragraph, out);
                    }
                    paragraph.append(line);
                    if (!last) paragraph.append('\n');
                    if (bare.isBlank() || WHOLE_LINE_BLOCK.matcher(bare).matches()) {
                        flush(paragraph, out);
                    }
                }
            } else {
                out.append(line);
                if (!last) out.append('\n');
                if (closing.matcher(bare).matches()) {
                    closing = null;
                }
            }
            if (last) break;
            start = end + 1;
        }
        flush(paragraph, out);
        return out.toString();
    }

    private static void flush(StringBuilder paragraph, StringBuilder out) {
        if (paragraph.isEmpty()) return;
        out.append(escapeInline(paragraph.toString()));
        paragraph.setLength(0);
    }

    private static String lastLine(StringBuilder paragraph) {
        int from = paragraph.lastIndexOf("\n", paragraph.length() - 2) + 1;
        String line = paragraph.substring(from);
        paragraph.setLength(from);
        return line;
    }

    private static String escapeCells(String row) {
        StringBuilder out = new StringBuilder(row.length() + 8);
        int cell = 0;
        for (int i = 0; i < row.length(); i++) {
            if (row.charAt(i) == '|' && (i == 0 || row.charAt(i - 1) != '\\')) {
                out.append(escapeInline(row.substring(cell, i))).append('|');
                cell = i + 1;
            }
        }
        return out.append(escapeInline(row.substring(cell))).toString();
    }

    private static Pattern closingFence(String fence) {
        return Pattern.compile("^ {0,3}" + Pattern.quote(fence) + "[~`]* *$");
    }

    public static String fenced(String text) {
        return fenced("", text);
    }

    public static String fenced(String info, String text) {
        String body = text == null ? "" : text;
        int longest = 0;
        int run = 0;
        for (int i = 0; i < body.length(); i++) {
            run = body.charAt(i) == '`' ? run + 1 : 0;
            longest = Math.max(longest, run);
        }
        String fence = "`".repeat(Math.max(3, longest + 1));
        return fence + (info == null ? "" : info) + "\n" + body + (body.endsWith("\n") ? "" : "\n") + fence;
    }

    private static String escapeInline(String text) {
        StringBuilder out = new StringBuilder(text.length() + 8);
        int i = 0;
        while (i < text.length()) {
            char c = text.charAt(i);
            if (c == '\\' && i + 1 < text.length() && text.charAt(i + 1) == '`') {
                out.append(text, i, i + 2);
                i += 2;
            } else if (c == '`') {
                int runEnd = i;
                while (runEnd < text.length() && text.charAt(runEnd) == '`') runEnd++;
                int close = closingRun(text, runEnd, runEnd - i);
                if (close >= 0) {
                    String span = text.substring(i, close);
                    out.append(uncertain(span) ? span.replace("<", "&lt;") : span);
                    i = close;
                } else {
                    out.append(text, i, runEnd);
                    i = runEnd;
                }
            } else if (c == '<') {
                Matcher link = AUTOLINK.matcher(text).region(i, text.length());
                if (link.lookingAt()) {
                    out.append(text, i, link.end());
                    i = link.end();
                } else {
                    out.append("&lt;");
                    i++;
                }
            } else {
                out.append(c);
                i++;
            }
        }
        return out.toString();
    }

    private static boolean uncertain(String span) {
        if (span.indexOf('\n') >= 0) return true;
        for (int i = span.indexOf('|'); i >= 0; i = span.indexOf('|', i + 1)) {
            if (i == 0 || span.charAt(i - 1) != '\\') return true;
        }
        return false;
    }

    private static int closingRun(String line, int from, int length) {
        int i = from;
        while (i < line.length()) {
            if (line.charAt(i) != '`') {
                i++;
                continue;
            }
            int runEnd = i;
            while (runEnd < line.length() && line.charAt(runEnd) == '`') runEnd++;
            if (runEnd - i == length) return runEnd;
            i = runEnd;
        }
        return -1;
    }
}
