package ai.mindconnect.sharedlock.file;

import ai.mindconnect.common.crypto.Sha256;
import ai.mindconnect.common.file.AtomicFiles;
import ai.mindconnect.sharedlock.SharedLockStore;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.LockSupport;
import java.util.concurrent.locks.ReentrantLock;

/**
 * {@link SharedLockStore} on a directory: one small file per held lock, and
 * every change a read-modify-write under an exclusive lock on the directory's
 * {@code .guard} file. That lock is an operating-system file lock, so the
 * store excludes between processes, not only between threads — any number of
 * processes, and store instances within one process, may open the same
 * directory.
 *
 * <p>A lock file holds the holder's token and the instant its lease ends, and
 * is replaced atomically ({@link AtomicFiles}); release deletes it. The guard
 * is held only for the few file operations of one call, never while a lock is
 * held, so {@link #acquire} still answers at once; a guard that stays taken for
 * {@link #GUARD_TIMEOUT} (a process stopped inside a call) throws.
 *
 * <p>What it guarantees: on one machine with a local file system, at most one
 * holder per lock at a time, judged by this machine's clock. What it does not:
 * on a network file system the guard relies on the server's lock support
 * (NFSv4 locks work, many SMB and older NFS setups do not lock reliably), and
 * leases are judged by the clock of whichever process asks, so machines sharing
 * a directory must agree on the time to well within a lease. Across nodes,
 * prefer the Postgres store, which judges by the database clock.
 */
public final class FileSharedLockStore implements SharedLockStore {

    /** How long a call waits for another call's few file operations before it gives up. */
    public static final Duration GUARD_TIMEOUT = Duration.ofSeconds(10);

    private static final String GUARD_FILE = ".guard";
    private static final String SUFFIX = ".lock";

    /** One per guard file in this JVM: the OS lock belongs to the process, so threads queue here first. */
    private static final Map<Path, ReentrantLock> IN_PROCESS = new ConcurrentHashMap<>();

    private record Held(String token, Instant expiresAt) { }

    @FunctionalInterface
    private interface Step<T> {
        T run() throws IOException;
    }

    private final Path dir;
    private final Path guard;
    private final Clock clock;

    /**
     * Opens (and creates) the lock directory.
     *
     * @param clock {@code Clock.systemUTC()} in production; a steerable clock makes lease expiry testable
     */
    public FileSharedLockStore(Path dir, Clock clock) {
        try {
            Files.createDirectories(dir);
            this.dir = dir.toRealPath();
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot open the lock directory " + dir, e);
        }
        this.guard = this.dir.resolve(GUARD_FILE);
        this.clock = clock;
    }

    @Override
    public Optional<String> acquire(String id, String key, Duration lease) {
        Path file = fileOf(id, key);
        return guarded(() -> {
            Optional<Held> held = read(file);
            if (held.isPresent() && !expired(held.get())) {
                return Optional.empty();
            }
            String token = UUID.randomUUID().toString();
            write(file, new Held(token, clock.instant().plus(lease)), id, key);
            return Optional.of(token);
        });
    }

    @Override
    public boolean renew(String id, String key, String token, Duration lease) {
        Path file = fileOf(id, key);
        return guarded(() -> {
            Optional<Held> held = read(file);
            // An expired lease is lost even when nobody has taken it yet.
            if (held.isEmpty() || expired(held.get()) || !held.get().token().equals(token)) {
                return false;
            }
            write(file, new Held(token, clock.instant().plus(lease)), id, key);
            return true;
        });
    }

    @Override
    public boolean release(String id, String key, String token) {
        Path file = fileOf(id, key);
        return guarded(() -> {
            Optional<Held> held = read(file);
            if (held.isEmpty() || !held.get().token().equals(token)) {
                return false;
            }
            Files.deleteIfExists(file);
            return !expired(held.get());
        });
    }

    @Override
    public Optional<Instant> heldUntil(String id, String key) {
        Path file = fileOf(id, key);
        return guarded(() -> read(file).filter(held -> !expired(held)).map(Held::expiresAt));
    }

    /** Hashed, so any id and key make a valid file name, and case-insensitive file systems keep "A" and "a" apart. */
    private Path fileOf(String id, String key) {
        return dir.resolve(Sha256.hex(id.length() + ":" + id + key) + SUFFIX);
    }

    private boolean expired(Held held) {
        return !clock.instant().isBefore(held.expiresAt());
    }

    private <T> T guarded(Step<T> step) {
        ReentrantLock inProcess = IN_PROCESS.computeIfAbsent(guard, path -> new ReentrantLock(true));
        try {
            if (!inProcess.tryLock(GUARD_TIMEOUT.toNanos(), TimeUnit.NANOSECONDS)) {
                throw new UncheckedIOException(new IOException("Lock directory " + dir + " stayed busy for " + GUARD_TIMEOUT));
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new UncheckedIOException(new IOException("Interrupted while waiting for " + guard, e));
        }
        try (FileChannel channel = FileChannel.open(guard, StandardOpenOption.CREATE, StandardOpenOption.WRITE);
             FileLock ignored = lockAcrossProcesses(channel)) {
            return step.run();
        } catch (IOException e) {
            throw new UncheckedIOException("Lock directory " + dir + ": " + e.getMessage(), e);
        } finally {
            inProcess.unlock();
        }
    }

    /** {@code tryLock} in a loop rather than {@code lock}, so a stopped process cannot hang this one forever. */
    private FileLock lockAcrossProcesses(FileChannel channel) throws IOException {
        long deadline = System.nanoTime() + GUARD_TIMEOUT.toNanos();
        while (true) {
            FileLock lock = channel.tryLock();
            if (lock != null) {
                return lock;
            }
            if (System.nanoTime() > deadline) {
                throw new IOException("another process kept " + guard + " locked for " + GUARD_TIMEOUT);
            }
            LockSupport.parkNanos(TimeUnit.MICROSECONDS.toNanos(200));
        }
    }

    /** The first two lines are token and end of lease; id and key follow for whoever looks into the directory. */
    private static Optional<Held> read(Path file) throws IOException {
        List<String> lines;
        try {
            lines = Files.readAllLines(file, StandardCharsets.UTF_8);
        } catch (NoSuchFileException e) {
            return Optional.empty();
        }
        if (lines.size() < 2) {
            return Optional.empty();            // nobody wrote this file through the store: it holds nothing
        }
        try {
            return Optional.of(new Held(lines.get(0), Instant.parse(lines.get(1))));
        } catch (DateTimeParseException e) {
            return Optional.empty();
        }
    }

    private static void write(Path file, Held held, String id, String key) throws IOException {
        AtomicFiles.writeString(file, held.token() + "\n" + held.expiresAt() + "\n" + id + "\n" + key + "\n");
    }
}
