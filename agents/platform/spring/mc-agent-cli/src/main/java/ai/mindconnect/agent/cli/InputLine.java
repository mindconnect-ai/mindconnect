package ai.mindconnect.agent.cli;

import java.util.ArrayList;
import java.util.List;

/**
 * The line being typed on the full screen: its text, where the cursor stands, and the lines entered
 * before. Kept apart from the terminal so that editing is the same wherever the line is drawn.
 */
final class InputLine {

    private final StringBuilder text = new StringBuilder();
    private final List<String> history = new ArrayList<>();
    private int cursor;
    /** Which entered line is shown; {@code history.size()} while the user's own line is. */
    private int historyAt;
    /** The user's own line while an entered one is shown. */
    private String own = "";

    String text() {
        return text.toString();
    }

    int cursor() {
        return cursor;
    }

    void set(String line) {
        text.setLength(0);
        text.append(line);
        cursor = text.length();
    }

    /** The line as entered; the line is empty afterwards, and a line with text is remembered. */
    String take() {
        String entered = text.toString();
        if (!entered.isBlank() && (history.isEmpty() || !history.getLast().equals(entered))) {
            history.add(entered);
        }
        historyAt = history.size();
        set("");
        return entered;
    }

    void insert(String typed) {
        text.insert(cursor, typed);
        cursor += typed.length();
    }

    void backspace() {
        if (cursor > 0) {
            int from = text.offsetByCodePoints(cursor, -1);
            text.delete(from, cursor);
            cursor = from;
        }
    }

    void delete() {
        if (cursor < text.length()) {
            text.delete(cursor, text.offsetByCodePoints(cursor, 1));
        }
    }

    void left() {
        cursor = cursor > 0 ? text.offsetByCodePoints(cursor, -1) : 0;
    }

    void right() {
        cursor = cursor < text.length() ? text.offsetByCodePoints(cursor, 1) : text.length();
    }

    void home() {
        cursor = 0;
    }

    void end() {
        cursor = text.length();
    }

    /** Removes the word before the cursor, with the spaces between it and the cursor. */
    void killWord() {
        int from = cursor;
        while (from > 0 && Character.isWhitespace(text.charAt(from - 1))) {
            from--;
        }
        while (from > 0 && !Character.isWhitespace(text.charAt(from - 1))) {
            from--;
        }
        text.delete(from, cursor);
        cursor = from;
    }

    /** Shows the line entered before the one shown. */
    void older() {
        if (historyAt == 0) {
            return;
        }
        if (historyAt == history.size()) {
            own = text.toString();
        }
        set(history.get(--historyAt));
    }

    /** Shows the line entered after the one shown, at last the user's own again. */
    void newer() {
        if (historyAt >= history.size()) {
            return;
        }
        historyAt++;
        set(historyAt == history.size() ? own : history.get(historyAt));
    }

    /**
     * Completes a command being typed: to the one command that starts with it, else as far as those
     * that do agree. Only a line that is one word beginning with a slash is a command being typed.
     */
    void complete(List<String> commands) {
        String typed = text.toString();
        if (!typed.startsWith("/") || typed.chars().anyMatch(Character::isWhitespace)) {
            return;
        }
        List<String> matching = commands.stream().filter(command -> command.startsWith(typed)).toList();
        if (matching.isEmpty()) {
            return;
        }
        String common = matching.getFirst();
        for (String command : matching) {
            int same = 0;
            while (same < common.length() && same < command.length() && common.charAt(same) == command.charAt(same)) {
                same++;
            }
            common = common.substring(0, same);
        }
        set(matching.size() == 1 ? common + " " : common);
    }
}
