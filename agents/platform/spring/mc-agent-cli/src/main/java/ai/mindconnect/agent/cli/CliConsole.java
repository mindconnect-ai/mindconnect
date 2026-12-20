package ai.mindconnect.agent.cli;

import java.io.BufferedReader;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.Charset;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import org.jline.keymap.KeyMap;
import org.jline.reader.Binding;
import org.jline.reader.EndOfFileException;
import org.jline.reader.LineReader;
import org.jline.reader.LineReaderBuilder;
import org.jline.reader.Reference;
import org.jline.reader.UserInterruptException;
import org.jline.reader.impl.LineReaderImpl;
import org.jline.terminal.Terminal;
import org.jline.terminal.TerminalBuilder;

/**
 * The CLI's terminal. Lines are read at a prompt; while a turn runs, an input line stays under the
 * turn's output, with what the turn does now above it: Esc or Ctrl+C cancel the turn, an entered line
 * is said into it. Without a terminal — input piped in, as in the tests — the same calls read and
 * print plainly, and nothing is read while a turn runs, so piped lines wait for their prompts.
 */
final class CliConsole implements Closeable {

    private static final String CANCEL_TURN = "mc-cancel-turn";
    private static final String SHOW_STATUS = "mc-show-status";
    /** How long a lone Esc waits for the rest of a key sequence such as an arrow's. */
    private static final long ESC_TIMEOUT_MILLIS = 100;

    /** The terminal and its reader; {@code null} without a terminal, where {@link #piped} reads. */
    private final Terminal terminal;
    private final LineReaderImpl reader;
    private final BufferedReader piped;
    /** What the turn does now, shown above the input line while a turn runs. */
    private volatile String status = "";
    /** What was typed while a turn ran and not entered: the next message starts with it. */
    private volatile String draft = "";

    private CliConsole(Terminal terminal, BufferedReader piped) {
        this.terminal = terminal;
        this.piped = piped;
        this.reader = terminal == null ? null : (LineReaderImpl) LineReaderBuilder.builder().terminal(terminal).build();
        if (reader != null) {
            reader.setVariable(LineReader.AMBIGUOUS_BINDING, ESC_TIMEOUT_MILLIS);
            // A widget called from another thread changes the line but does not draw it.
            reader.getWidgets().put(SHOW_STATUS, () -> {
                reader.setPrompt(turnPrompt());
                reader.redisplay();
                terminal.flush();
                return true;
            });
        }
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

    /** The tab key completes these commands from here on; without a terminal there is no tab key. */
    void completeCommands(List<String> commands) {
        if (reader != null) {
            reader.setCompleter(new SlashCommandCompleter(commands));
        }
    }

    boolean interactive() {
        return reader != null;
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

    private String read(String prompt, String buffer) {
        System.out.print(reader == null ? prompt : "");
        System.out.flush();
        try {
            String line = reader == null ? piped.readLine() : reader.readLine(prompt, null, (Character) null, buffer);
            if (line == null) {
                throw new NoSuchElementException("The input has ended");
            }
            return line;
        } catch (EndOfFileException | UserInterruptException e) {
            throw new NoSuchElementException("The input has ended");
        } catch (IOException e) {
            throw new UncheckedIOException("The input could not be read", e);
        }
    }

    /** Prints a whole line: above the input line while one is shown. */
    void println(String line) {
        if (reader != null && reader.isReading()) {
            reader.printAbove(line);
        } else {
            System.out.println(line);
        }
    }

    /** How many columns a line has; 0 where that is not known. */
    int width() {
        return reader == null ? 0 : terminal.getWidth();
    }

    /** Shows what the turn does now above the input line; empty for nothing. Shown only in a terminal. */
    void status(String text) {
        status = text;
        if (reader != null && reader.isReading()) {
            callWhileReading(SHOW_STATUS);
        }
    }

    /**
     * Keeps the input line under the turn's output until {@code turn} is done. Esc and Ctrl+C call
     * {@code cancel}; an entered line goes to {@code said}. What is typed and not entered when the turn
     * is done stays for {@link #nextMessage}. Without a terminal this only waits for the turn.
     */
    void whileRunning(Future<?> turn, Runnable cancel, Consumer<String> said) {
        if (reader == null) {
            awaitDone(turn);
            return;
        }
        KeyMap<Binding> main = reader.getKeyMaps().get(LineReader.MAIN);
        reader.getWidgets().put(CANCEL_TURN, () -> {
            cancel.run();
            return true;
        });
        main.bind(new Reference(CANCEL_TURN), KeyMap.esc());
        reader.setOpt(LineReader.Option.ERASE_LINE_ON_FINISH);
        CountDownLatch left = new CountDownLatch(1);
        Thread ender = Thread.ofVirtual().start(() -> endInput(turn, left));
        try {
            while (!turn.isDone()) {
                String line;
                try {
                    line = reader.readLine(turnPrompt());
                } catch (UserInterruptException e) {
                    if (turn.isDone()) {
                        draft = e.getPartialLine();
                        break;
                    }
                    cancel.run();
                    continue;
                } catch (EndOfFileException e) {
                    cancel.run();
                    break;
                }
                if (!line.isBlank()) {
                    said.accept(line.strip());
                }
            }
        } finally {
            // An interrupt that came after the line was read is no longer meant for anything.
            Thread.interrupted();
            left.countDown();
            main.unbind(KeyMap.esc());
            reader.unsetOpt(LineReader.Option.ERASE_LINE_ON_FINISH);
            reader.getWidgets().remove(CANCEL_TURN);
            status = "";
        }
        try {
            ender.join();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /**
     * Ends the input line once the turn is done, as Ctrl+C would: the reader waits for a key and takes
     * nothing else, so it is interrupted. It may be between two lines just then, where the interrupt
     * does nothing, so it is told again until the input has left.
     */
    private void endInput(Future<?> turn, CountDownLatch left) {
        awaitDone(turn);
        try {
            while (!left.await(20, TimeUnit.MILLISECONDS)) {
                terminal.raise(Terminal.Signal.INT);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /** Calls a widget from outside the reading thread; nothing when the reader stopped reading meanwhile. */
    private void callWhileReading(String widget) {
        try {
            reader.callWidget(widget);
        } catch (IllegalStateException notReading) {
            // The line was just entered or ended; the next read shows the prompt as it is now.
        }
    }

    private String turnPrompt() {
        return status.isEmpty() ? "› " : "\033[90m" + status + "\033[0m\n› ";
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

    /** Gives the terminal back as it was; {@code System.in} stays open without one. */
    @Override
    public void close() {
        if (terminal == null) {
            return;
        }
        try {
            terminal.close();
        } catch (IOException e) {
            throw new UncheckedIOException("The terminal could not be closed", e);
        }
    }
}
