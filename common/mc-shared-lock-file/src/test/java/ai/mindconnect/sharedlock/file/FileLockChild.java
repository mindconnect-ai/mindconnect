package ai.mindconnect.sharedlock.file;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Clock;
import java.time.Duration;
import java.util.Optional;

/**
 * A separate JVM for {@link FileSharedLockStoreTest}: proves exclusion between
 * processes, which threads of one JVM cannot.
 *
 * <p>{@code take <dir> <name> -} takes the lock, prints the token and exits
 * holding it. {@code take-turns <dir> <name> <journal>} takes the lock
 * {@link #TURNS} times and writes "enter" and "exit" into the journal while it
 * holds it; two holders at once would interleave their lines.
 */
public final class FileLockChild {

    static final String ID = "crawl-1";
    static final String KEY = "out-dir";
    static final int TURNS = 20;

    private FileLockChild() {
    }

    public static void main(String[] args) throws Exception {
        FileSharedLockStore locks = new FileSharedLockStore(Path.of(args[1]), Clock.systemUTC());
        String name = args[2];
        if (args[0].equals("take")) {
            System.out.println(locks.acquire(ID, KEY, Duration.ofMinutes(5)).orElseThrow());
            return;
        }
        Path journal = Path.of(args[3]);
        for (int turn = 0; turn < TURNS; turn++) {
            Optional<String> token;
            while ((token = locks.acquire(ID, KEY, Duration.ofMinutes(1))).isEmpty()) {
                Thread.sleep(1);
            }
            append(journal, "enter " + name);
            Thread.sleep(2);
            append(journal, "exit " + name);
            if (!locks.release(ID, KEY, token.get())) {
                throw new IllegalStateException("lost the lock while holding it");
            }
        }
    }

    private static void append(Path journal, String line) throws Exception {
        Files.writeString(journal, line + "\n", StandardOpenOption.CREATE, StandardOpenOption.APPEND);
    }
}
