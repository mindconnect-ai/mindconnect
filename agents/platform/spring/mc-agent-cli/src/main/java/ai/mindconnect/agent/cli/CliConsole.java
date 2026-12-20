package ai.mindconnect.agent.cli;

import java.io.BufferedReader;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.PrintStream;
import java.io.UncheckedIOException;
import java.nio.charset.Charset;
import java.nio.file.Path;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

import org.jline.terminal.Attributes;
import org.jline.terminal.Size;
import org.jline.terminal.Terminal;
import org.jline.terminal.TerminalBuilder;
import org.jline.utils.Display;
import org.jline.utils.InfoCmp.Capability;

/**
 * The CLI's terminal, taken whole: a header, the conversation, what the turn does now, the input line
 * and a line of keys ({@link ChatScreen}). Everything printed to {@code System.out} goes into the
 * conversation. The input line is there at a prompt and while a turn runs, where Esc or Ctrl+C cancel
 * the turn and an entered line is said into it. Without a terminal — input piped in, as in the tests —
 * the same calls read and print plainly, and nothing is read while a turn runs, so piped lines wait
 * for their prompts.
 */
final class CliConsole implements Closeable {

    /** What the user did at a list: chose an option, asked to delete one, or went back. */
    record Pick(Kind kind, int index) {

        enum Kind { CHOSEN, DELETE, BACK }
    }

    /** How long the screen waits for a key before it looks whether the turn ended or the window changed. */
    private static final long TICK_MILLIS = 100;
    private static final String PASTE_MARKS_ON = "\033[?2004h";
    private static final String PASTE_MARKS_OFF = "\033[?2004l";
    private static final String PROMPT_KEYS = " Enter send · ↑↓ PgUp PgDn scroll · / commands · Ctrl+V image · Ctrl+P earlier lines · Ctrl+C leave";
    private static final String TURN_KEYS = " Esc cancel the turn · Enter say something into it · ↑↓ PgUp PgDn scroll";
    private static final String LIST_KEYS = " ↑↓ choose · Enter open · Esc back";

    /** The terminal and what draws on it and reads its keys; {@code null} without a terminal, where {@link #piped} reads. */
    private final Terminal terminal;
    private final Display display;
    private final Keyboard keyboard;
    private final Attributes attributesBefore;
    private final PrintStream outBefore;
    private final BufferedReader piped;
    private final ChatScreen screen = new ChatScreen();
    private final InputLine input = new InputLine();
    private final ClipboardImageReader clipboardImageReader = new ClipboardImageReader(System.getProperty("os.name"));
    /** The commands offered while one is typed, by name, each with the line that says what it does. */
    private SortedMap<String, String> commands = new TreeMap<>();
    /** What was typed while a turn ran and not entered: the next message starts with it. */
    private String draft = "";

    private CliConsole(Terminal terminal, BufferedReader piped) {
        this.terminal = terminal;
        this.piped = piped;
        this.outBefore = System.out;
        if (terminal == null) {
            this.display = null;
            this.keyboard = null;
            this.attributesBefore = null;
            return;
        }
        this.attributesBefore = terminal.enterRawMode();
        // Ctrl+C is a key here: it cancels a turn or leaves at a prompt, and must not end the process.
        Attributes raw = terminal.getAttributes();
        raw.setLocalFlag(Attributes.LocalFlag.ISIG, false);
        terminal.setAttributes(raw);
        terminal.puts(Capability.enter_ca_mode);
        // The other screen keeps the cursor where it was: the drawing starts from an empty screen's first cell.
        terminal.puts(Capability.clear_screen);
        terminal.puts(Capability.keypad_xmit);
        terminal.writer().write(PASTE_MARKS_ON);
        terminal.flush();
        this.display = new Display(terminal, true);
        this.keyboard = new Keyboard(terminal);
        screen.keys(PROMPT_KEYS);
        System.setOut(new PrintStream(new OutputStream() {
            @Override
            public void write(int b) {
                write(new byte[] {(byte) b}, 0, 1);
            }

            @Override
            public void write(byte[] bytes, int from, int length) {
                screen.print(new String(bytes, from, length, StandardCharsets.UTF_8));
                draw();
            }
        }, true, StandardCharsets.UTF_8));
    }

    /**
     * The terminal the CLI runs in, or {@code System.in} and {@code System.out} read and written line
     * by line where there is none.
     */
    static CliConsole open() {
        if (System.console() == null) {
            return new CliConsole(null, new BufferedReader(new InputStreamReader(System.in, Charset.defaultCharset())));
        }
        try {
            return new CliConsole(TerminalBuilder.builder().system(true).build(), null);
        } catch (IOException e) {
            throw new UncheckedIOException("The terminal could not be opened", e);
        }
    }

    /**
     * Offers these commands from here on while one is typed, each with the line that says what it
     * does; without a terminal nothing is offered.
     */
    void offerCommands(Map<String, String> commands) {
        this.commands = new TreeMap<>(commands);
    }

    boolean interactive() {
        return terminal != null;
    }

    /** Shows what the screen is about in its first row: the agent, the session. Shown only in a terminal. */
    void header(String text) {
        screen.header(text);
        draw();
    }

    /**
     * A line typed at {@code prompt}.
     *
     * @throws NoSuchElementException when the input has ended, or the user left with Ctrl+C or Ctrl+D
     */
    String nextLine(String prompt) {
        return read(prompt, "");
    }

    /** A message typed at {@code prompt}, starting with what was typed and not entered while the last turn ran. */
    String nextMessage(String prompt) {
        String typed = draft;
        draft = "";
        return read(prompt, typed);
    }

    private String read(String prompt, String typed) {
        if (terminal == null) {
            System.out.print(prompt);
            System.out.flush();
            try {
                String line = piped.readLine();
                if (line == null) {
                    throw new NoSuchElementException("The input has ended");
                }
                return line;
            } catch (IOException e) {
                throw new UncheckedIOException("The input could not be read", e);
            }
        }
        // A prompt that leaves no room to type stands above the input line.
        String shown = prompt.length() > terminal.getWidth() / 2 ? "› " : prompt;
        if (!shown.equals(prompt)) {
            screen.print(prompt + "\n");
        }
        input.set(typed);
        screen.keys(PROMPT_KEYS);
        String line = edit(shown, () -> false, null);
        screen.print(shown + line + "\n");
        return line;
    }

    /**
     * Shows a list and lets the user choose from it: with the arrow keys and enter in a terminal, by
     * number without one. {@code deletable} offers to delete the marked option.
     *
     * @throws NoSuchElementException when the input has ended, or the user left with Ctrl+C or Ctrl+D
     */
    Pick pick(String title, List<String> options, boolean deletable) {
        return terminal == null ? pickByNumber(title, options, deletable) : pickByArrow(title, options, deletable);
    }

    private Pick pickByNumber(String title, List<String> options, boolean deletable) {
        while (true) {
            System.out.println("\n" + title);
            for (int i = 0; i < options.size(); i++) {
                System.out.println("  " + (i + 1) + ") " + options.get(i));
            }
            String typed = nextLine("Select (number)" + (deletable ? ", /delete <n>" : "") + ", or /back: ").trim();
            if (typed.isEmpty() || typed.equals("/back") || typed.equals("/quit") || typed.equals("/exit")) {
                return new Pick(Pick.Kind.BACK, -1);
            }
            boolean delete = deletable && typed.startsWith("/delete ");
            try {
                int index = Integer.parseInt(delete ? typed.substring("/delete ".length()).trim() : typed) - 1;
                if (index >= 0 && index < options.size()) {
                    return new Pick(delete ? Pick.Kind.DELETE : Pick.Kind.CHOSEN, index);
                }
            } catch (NumberFormatException notANumber) {
                // Said below, as for a number that is not in the list.
            }
            System.out.println("[Invalid selection, please try again.]");
        }
    }

    private Pick pickByArrow(String title, List<String> options, boolean deletable) {
        int marked = 0;
        screen.keys(LIST_KEYS + (deletable ? " · d delete" : ""));
        try {
            while (true) {
                screen.menu(title, options, marked);
                draw();
                Optional<Keyboard.Stroke> stroke = keyboard.next(TICK_MILLIS);
                if (stroke.isEmpty()) {
                    continue;
                }
                switch (stroke.get().key()) {
                    case UP -> marked = Math.max(0, marked - 1);
                    case DOWN -> marked = Math.min(options.size() - 1, marked + 1);
                    case HOME, PAGE_UP -> marked = 0;
                    case END, PAGE_DOWN -> marked = options.size() - 1;
                    case ENTER -> {
                        return new Pick(Pick.Kind.CHOSEN, marked);
                    }
                    case ESCAPE -> {
                        return new Pick(Pick.Kind.BACK, -1);
                    }
                    case INTERRUPT, END_OF_INPUT -> throw new NoSuchElementException("The input has ended");
                    case TEXT -> {
                        if (deletable && stroke.get().text().equals("d") && confirmed(options.get(marked))) {
                            return new Pick(Pick.Kind.DELETE, marked);
                        }
                        screen.keys(LIST_KEYS + (deletable ? " · d delete" : ""));
                    }
                    default -> { }
                }
            }
        } finally {
            screen.noMenu();
            screen.keys(PROMPT_KEYS);
        }
    }

    /** One key decides, since a deleted entry does not come back and {@code d} is easily hit by mistake. */
    private boolean confirmed(String option) {
        screen.keys(" Delete " + option + "? y delete · any other key keep");
        while (true) {
            draw();
            Optional<Keyboard.Stroke> stroke = keyboard.next(TICK_MILLIS);
            if (stroke.isPresent()) {
                return stroke.get().key() == Keyboard.Key.TEXT && stroke.get().text().equalsIgnoreCase("y");
            }
        }
    }

    /** Prints a whole line into the conversation. */
    void println(String line) {
        System.out.println(line);
    }

    /** Shows a line still being written under the conversation, in place of the one shown before; empty for none. Shown only in a terminal. */
    void draft(String line) {
        screen.draft(line);
        draw();
    }

    /** A renderer for one agent text shown here: styled in a terminal, as written where the output is piped. */
    MarkdownRenderer markdown() {
        return new MarkdownRenderer(terminal != null);
    }

    /** Shows what the turn does now above the input line; empty for nothing. Shown only in a terminal. */
    void status(String text) {
        screen.status(text);
        draw();
    }

    /**
     * Keeps the input line until {@code turn} is done. Esc and Ctrl+C call {@code cancel}; an entered
     * line goes to {@code said}. What is typed and not entered when the turn is done stays for
     * {@link #nextMessage}. Without a terminal this only waits for the turn.
     */
    void whileRunning(Future<?> turn, Runnable cancel, Consumer<String> said) {
        if (terminal == null) {
            awaitDone(turn);
            return;
        }
        screen.keys(TURN_KEYS);
        input.set("");
        while (!turn.isDone()) {
            String line = edit("› ", turn::isDone, cancel);
            if (line != null && !line.isBlank()) {
                said.accept(line.strip());
            }
        }
        draft = input.text();
        input.set("");
        screen.keys(PROMPT_KEYS);
        status("");
    }

    /**
     * Shows the input line at {@code prompt} and edits it with the keys typed, until a line is entered
     * or {@code over} holds.
     *
     * @param interrupted what Esc and Ctrl+C do; {@code null} where Esc does nothing and Ctrl+C leaves
     * @return the entered line, or {@code null} when {@code over} came to hold first
     */
    private String edit(String prompt, BooleanSupplier over, Runnable interrupted) {
        screen.prompt(prompt);
        int marked = 0;
        String closedFor = null;
        while (true) {
            String typed = input.text();
            List<String> offered = typed.equals(closedFor) ? List.of() : input.matching(commands.keySet());
            marked = Math.min(marked, Math.max(0, offered.size() - 1));
            screen.suggestions(offered.stream()
                    .map(name -> String.format("%-16s %s", name, commands.get(name))).toList(), marked);
            draw();
            if (over.getAsBoolean()) {
                return null;
            }
            Optional<Keyboard.Stroke> stroke = keyboard.next(TICK_MILLIS);
            if (stroke.isEmpty()) {
                continue;
            }
            synchronized (display) {
                switch (stroke.get().key()) {
                    case ENTER -> {
                        if (!offered.isEmpty() && !offered.get(marked).equals(typed)) {
                            input.set(offered.get(marked) + " ");
                            break;
                        }
                        screen.suggestions(List.of(), 0);
                        screen.scrollToEnd();
                        return input.take();
                    }
                    case ESCAPE -> {
                        if (!offered.isEmpty()) {
                            closedFor = typed;
                        } else if (interrupted != null) {
                            interrupted.run();
                        }
                    }
                    case INTERRUPT, END_OF_INPUT -> {
                        if (interrupted == null) {
                            throw new NoSuchElementException("The input has ended");
                        }
                        interrupted.run();
                    }
                    case TEXT, PASTE -> input.insert(stroke.get().text());
                    case PASTE_IMAGE -> pasteImage();
                    case BACKSPACE -> input.backspace();
                    case DELETE -> input.delete();
                    case LEFT -> input.left();
                    case RIGHT -> input.right();
                    case HOME -> input.home();
                    case END -> input.end();
                    case KILL_LINE -> input.set("");
                    case KILL_WORD -> input.killWord();
                    case OLDER -> input.older();
                    case NEWER -> input.newer();
                    case COMPLETE -> {
                        if (!offered.isEmpty()) {
                            input.set(offered.get(marked) + " ");
                        }
                    }
                    case UP -> {
                        if (offered.isEmpty()) {
                            screen.scroll(1);
                        } else {
                            marked = Math.max(0, marked - 1);
                        }
                    }
                    case DOWN -> {
                        if (offered.isEmpty()) {
                            screen.scroll(-1);
                        } else {
                            marked = Math.min(offered.size() - 1, marked + 1);
                        }
                    }
                    case PAGE_UP -> screen.scroll(Math.max(1, terminal.getHeight() - 5));
                    case PAGE_DOWN -> screen.scroll(-Math.max(1, terminal.getHeight() - 5));
                }
            }
        }
    }

    /** Puts the clipboard's image into the line as the path of a file, which a message sends as an image. */
    private void pasteImage() {
        Optional<String> path = clipboardImageReader.read().map(Path::toString);
        path.ifPresent(file -> input.insert((file.contains(" ") ? "'" + file + "'" : file) + " "));
        screen.status(path.isPresent() ? "" : "No image in the clipboard.");
    }

    /** Draws the screen as it stands now; whoever prints or types calls it, from any thread. */
    private void draw() {
        if (terminal == null) {
            return;
        }
        synchronized (display) {
            Size size = terminal.getSize();
            int height = Math.max(5, size.getRows());
            int width = Math.max(20, size.getColumns());
            display.resize(height, width);
            display.update(screen.rows(height, width, input), size.cursorPos(height - 2, screen.cursorColumn()));
        }
    }

    private static void awaitDone(Future<?> turn) {
        try {
            turn.get();
        } catch (ExecutionException e) {
            // Whoever runs the turn reads its outcome; here it only has to be over.
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /** Gives the terminal back as it was, with the screen it showed before; {@code System.in} stays open without one. */
    @Override
    public void close() {
        if (terminal == null) {
            return;
        }
        System.setOut(outBefore);
        terminal.writer().write(PASTE_MARKS_OFF);
        terminal.puts(Capability.keypad_local);
        terminal.puts(Capability.exit_ca_mode);
        terminal.flush();
        terminal.setAttributes(attributesBefore);
        try {
            terminal.close();
        } catch (IOException e) {
            throw new UncheckedIOException("The terminal could not be closed", e);
        }
    }
}
