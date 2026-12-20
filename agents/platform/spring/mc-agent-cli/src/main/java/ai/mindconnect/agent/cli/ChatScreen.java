package ai.mindconnect.agent.cli;

import java.util.ArrayList;
import java.util.List;

import org.jline.utils.AttributedString;
import org.jline.utils.AttributedStringBuilder;
import org.jline.utils.AttributedStyle;

/**
 * What the full screen shows, and how it is laid out for a terminal of a given size: a header, the
 * conversation or a list to choose from, what the turn does now, the input line and a line of keys.
 * It draws nothing itself, so the layout is the same for a terminal and for a test.
 */
final class ChatScreen {

    /** Lines kept of the conversation; older ones are in the session, read with /history. */
    private static final int KEPT_LINES = 5000;
    private static final AttributedStyle DIM = AttributedStyle.DEFAULT.foreground(AttributedStyle.BRIGHT + AttributedStyle.BLACK);

    /** A list shown in place of the conversation, one of its options marked. */
    private record Menu(String title, List<String> options, int marked) { }

    private final List<AttributedString> conversation = new ArrayList<>();
    /** The text printed after the last line break. */
    private final StringBuilder unfinished = new StringBuilder();
    /** A line still being written, shown after the conversation until it joins it. */
    private String draft = "";
    private String header = "";
    private String status = "";
    private String prompt = "";
    private String keys = "";
    private Menu menu;
    /** Commands offered above the input row while one is typed; no title, and empty when none is. */
    private Menu offered = new Menu("", List.of(), 0);
    private static final int SUGGESTIONS_SHOWN = 8;
    /** How many rows the conversation is scrolled back from its end. */
    private int scrolledBack;
    private int cursorColumn;

    synchronized void header(String text) {
        header = text;
    }

    synchronized void draft(String line) {
        draft = line;
    }

    synchronized void status(String text) {
        status = text;
    }

    synchronized void prompt(String text) {
        prompt = text;
    }

    synchronized void keys(String text) {
        keys = text;
    }

    synchronized void menu(String title, List<String> options, int marked) {
        menu = new Menu(title, List.copyOf(options), marked);
    }

    synchronized void noMenu() {
        menu = null;
    }

    /** Offers these lines above the input row, one of them marked; an empty list offers nothing. */
    synchronized void suggestions(List<String> lines, int marked) {
        offered = new Menu("", List.copyOf(lines), marked);
    }

    /** Adds printed text to the conversation; a line counts once its line break is printed. */
    synchronized void print(String text) {
        unfinished.append(text.replace("\r", ""));
        for (int end = unfinished.indexOf("\n"); end >= 0; end = unfinished.indexOf("\n")) {
            conversation.add(AttributedString.fromAnsi(unfinished.substring(0, end)));
            unfinished.delete(0, end + 1);
        }
        if (conversation.size() > KEPT_LINES) {
            conversation.subList(0, conversation.size() - KEPT_LINES).clear();
        }
    }

    /** Scrolls the conversation back by {@code rows}, forward for a negative number; the layout keeps it in range. */
    synchronized void scroll(int rows) {
        scrolledBack = Math.max(0, scrolledBack + rows);
    }

    synchronized void scrollToEnd() {
        scrolledBack = 0;
    }

    /** The column of the cursor in the input row of the rows laid out last. */
    synchronized int cursorColumn() {
        return cursorColumn;
    }

    /** The rows of a terminal {@code height} high and {@code width} wide, top to bottom, with the input line as it stands. */
    synchronized List<AttributedString> rows(int height, int width, InputLine input) {
        int bodyHeight = Math.max(1, height - 4);
        List<AttributedString> rows = new ArrayList<>();
        rows.add(fitted(new AttributedString(" " + header, AttributedStyle.INVERSE), width, AttributedStyle.INVERSE));
        List<AttributedString> offeredRows = menu == null
                ? optionRows(offered, Math.min(SUGGESTIONS_SHOWN, bodyHeight - 1), width) : List.of();
        List<AttributedString> body = menu == null
                ? conversationRows(bodyHeight - offeredRows.size(), width) : menuRows(bodyHeight, width);
        rows.addAll(body);
        for (int i = body.size() + offeredRows.size(); i < bodyHeight; i++) {
            rows.add(AttributedString.EMPTY);
        }
        rows.addAll(offeredRows);
        String above = scrolledBack > 0 && menu == null ? "↓ " + scrolledBack + " more lines below · PgDn" : status;
        rows.add(fitted(new AttributedString(above, DIM), width, AttributedStyle.DEFAULT));
        rows.add(menu == null ? inputRow(width, input) : AttributedString.EMPTY);
        rows.add(fitted(new AttributedString(keys, DIM), width, AttributedStyle.DEFAULT));
        return rows;
    }

    private List<AttributedString> conversationRows(int height, int width) {
        List<AttributedString> wrapped = new ArrayList<>();
        for (AttributedString line : conversation) {
            wrapped.addAll(wrapped(line, width));
        }
        if (!unfinished.isEmpty()) {
            wrapped.addAll(wrapped(AttributedString.fromAnsi(unfinished.toString()), width));
        }
        if (!draft.isEmpty()) {
            wrapped.addAll(wrapped(AttributedString.fromAnsi(draft), width));
        }
        scrolledBack = Math.min(scrolledBack, Math.max(0, wrapped.size() - height));
        int end = wrapped.size() - scrolledBack;
        return new ArrayList<>(wrapped.subList(Math.max(0, end - height), end));
    }

    /** The rows a line takes: broken at the last space that fits, or at the edge where a word is longer than a row. */
    private static List<AttributedString> wrapped(AttributedString line, int width) {
        List<AttributedString> rows = new ArrayList<>();
        AttributedString rest = line;
        while (rest.columnLength() > width) {
            AttributedString row = rest.columnSubSequence(0, width);
            int space = rest.charAt(row.length()) == ' ' ? row.length() : row.toString().lastIndexOf(' ');
            rows.add(space > 0 ? rest.subSequence(0, space) : row);
            rest = rest.subSequence(space > 0 ? space + 1 : row.length(), rest.length());
        }
        rows.add(rest);
        return rows;
    }

    private List<AttributedString> menuRows(int height, int width) {
        List<AttributedString> rows = new ArrayList<>();
        rows.add(AttributedString.EMPTY);
        rows.add(fitted(new AttributedString("  " + menu.title(), AttributedStyle.BOLD), width, AttributedStyle.DEFAULT));
        rows.add(AttributedString.EMPTY);
        rows.addAll(optionRows(menu, Math.max(1, height - rows.size()), width));
        return rows;
    }

    /** At most {@code shown} options of a list, the marked one among them. */
    private static List<AttributedString> optionRows(Menu list, int shown, int width) {
        List<AttributedString> rows = new ArrayList<>();
        int first = Math.max(0, Math.min(list.marked() - shown / 2, list.options().size() - shown));
        for (int i = first; i < Math.min(list.options().size(), first + shown); i++) {
            boolean marked = i == list.marked();
            rows.add(fitted(new AttributedString((marked ? "  ❯ " : "    ") + list.options().get(i),
                    marked ? AttributedStyle.BOLD : AttributedStyle.DEFAULT), width, AttributedStyle.DEFAULT));
        }
        return rows;
    }

    /** The prompt and the part of the line around the cursor that fits; a line break in the text shows as ↵. */
    private AttributedString inputRow(int width, InputLine input) {
        String shownPrompt = prompt;
        String text = input.text().replace('\n', '↵');
        int room = Math.max(1, width - shownPrompt.length() - 1);
        int from = Math.max(0, input.cursor() - room);
        String visible = text.substring(from, Math.min(text.length(), from + room));
        cursorColumn = shownPrompt.length() + new AttributedString(text.substring(from, input.cursor())).columnLength();
        return new AttributedStringBuilder().append(shownPrompt, AttributedStyle.BOLD).append(visible).toAttributedString();
    }

    private static AttributedString fitted(AttributedString line, int width, AttributedStyle fill) {
        if (line.columnLength() >= width) {
            return line.columnSubSequence(0, width);
        }
        return new AttributedStringBuilder().append(line)
                .append(" ".repeat(width - line.columnLength()), fill).toAttributedString();
    }
}
