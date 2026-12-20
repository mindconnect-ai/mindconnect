package ai.mindconnect.agent.cli;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Optional;

import org.jline.keymap.BindingReader;
import org.jline.keymap.KeyMap;
import org.jline.terminal.Terminal;
import org.jline.utils.InfoCmp.Capability;
import org.jline.utils.NonBlockingReader;

/**
 * The keys of a terminal in raw mode, one at a time and with a time limit, so that whoever reads them
 * can look after other things between two keys: a turn that ended, a window that changed its size.
 */
final class Keyboard {

    enum Key {
        TEXT, ENTER, ESCAPE, INTERRUPT, END_OF_INPUT, BACKSPACE, DELETE, LEFT, RIGHT, HOME, END, UP, DOWN,
        PAGE_UP, PAGE_DOWN, COMPLETE, OLDER, NEWER, KILL_LINE, KILL_WORD, PASTE, PASTE_IMAGE
    }

    /** A key, and for {@link Key#TEXT} and {@link Key#PASTE} what was typed or pasted. */
    record Stroke(Key key, String text) { }

    private static final String PASTE_END = "\033[201~";
    /** How long a lone Esc waits for the rest of a key sequence such as an arrow's. */
    private static final long ESCAPE_MILLIS = 100;

    private final NonBlockingReader input;
    private final BindingReader reader;
    private final KeyMap<Key> keys = new KeyMap<>();

    Keyboard(Terminal terminal) {
        this.input = terminal.reader();
        this.reader = new BindingReader(input);
        keys.setUnicode(Key.TEXT);
        keys.setAmbiguousTimeout(ESCAPE_MILLIS);
        for (char c = ' '; c < 127; c++) {
            keys.bind(Key.TEXT, String.valueOf(c));
        }
        keys.bind(Key.ENTER, "\r", "\n");
        keys.bind(Key.ESCAPE, KeyMap.esc());
        keys.bind(Key.INTERRUPT, KeyMap.ctrl('C'));
        keys.bind(Key.END_OF_INPUT, KeyMap.ctrl('D'));
        keys.bind(Key.BACKSPACE, KeyMap.del(), KeyMap.ctrl('H'));
        keys.bind(Key.COMPLETE, "\t");
        keys.bind(Key.OLDER, KeyMap.ctrl('P'), KeyMap.alt("[A"), "\033[1;3A");
        keys.bind(Key.NEWER, KeyMap.ctrl('N'), KeyMap.alt("[B"), "\033[1;3B");
        keys.bind(Key.KILL_LINE, KeyMap.ctrl('U'));
        keys.bind(Key.KILL_WORD, KeyMap.ctrl('W'));
        keys.bind(Key.PASTE_IMAGE, KeyMap.ctrl('V'));
        keys.bind(Key.HOME, KeyMap.ctrl('A'), "\033[H", "\033OH", "\033[1~");
        keys.bind(Key.END, KeyMap.ctrl('E'), "\033[F", "\033OF", "\033[4~");
        keys.bind(Key.LEFT, "\033[D", "\033OD");
        keys.bind(Key.RIGHT, "\033[C", "\033OC");
        keys.bind(Key.UP, "\033[A", "\033OA");
        keys.bind(Key.DOWN, "\033[B", "\033OB");
        keys.bind(Key.DELETE, "\033[3~");
        keys.bind(Key.PAGE_UP, "\033[5~");
        keys.bind(Key.PAGE_DOWN, "\033[6~");
        keys.bind(Key.PASTE, "\033[200~");
        bindCapability(terminal, Key.LEFT, Capability.key_left);
        bindCapability(terminal, Key.RIGHT, Capability.key_right);
        bindCapability(terminal, Key.UP, Capability.key_up);
        bindCapability(terminal, Key.DOWN, Capability.key_down);
        bindCapability(terminal, Key.PAGE_UP, Capability.key_ppage);
        bindCapability(terminal, Key.PAGE_DOWN, Capability.key_npage);
        bindCapability(terminal, Key.HOME, Capability.key_home);
        bindCapability(terminal, Key.END, Capability.key_end);
        bindCapability(terminal, Key.DELETE, Capability.key_dc);
    }

    private void bindCapability(Terminal terminal, Key key, Capability capability) {
        String sequence = KeyMap.key(terminal, capability);
        if (sequence != null && !sequence.isEmpty()) {
            keys.bind(key, sequence);
        }
    }

    /**
     * The next key, or empty when none came within {@code millis}; {@link Key#END_OF_INPUT} when the
     * terminal is gone.
     */
    Optional<Stroke> next(long millis) {
        try {
            int waiting = input.peek(millis);
            if (waiting == NonBlockingReader.READ_EXPIRED) {
                return Optional.empty();
            }
            if (waiting == NonBlockingReader.EOF) {
                return Optional.of(new Stroke(Key.END_OF_INPUT, ""));
            }
        } catch (IOException e) {
            throw new UncheckedIOException("The keyboard could not be read", e);
        }
        Key key = reader.readBinding(keys);
        if (key == null) {
            return Optional.empty();
        }
        return Optional.of(new Stroke(key, switch (key) {
            case TEXT -> reader.getLastBinding();
            case PASTE -> pasted();
            default -> "";
        }));
    }

    /** What the terminal sends between the marks of a paste, line breaks as they are. */
    private String pasted() {
        StringBuilder pasted = new StringBuilder();
        while (!pasted.toString().endsWith(PASTE_END)) {
            int c = reader.readCharacter();
            if (c < 0) {
                return pasted.toString();
            }
            pasted.appendCodePoint(c);
        }
        return pasted.substring(0, pasted.length() - PASTE_END.length()).replace("\r\n", "\n").replace('\r', '\n');
    }
}
