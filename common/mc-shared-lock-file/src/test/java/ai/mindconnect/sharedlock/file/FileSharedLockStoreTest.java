package ai.mindconnect.sharedlock.file;

import ai.mindconnect.sharedlock.SharedLockStore;
import ai.mindconnect.sharedlock.SharedLockStoreContract;
import ai.mindconnect.sharedlock.TestClock;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

class FileSharedLockStoreTest extends SharedLockStoreContract {

    @TempDir
    Path dir;

    private final TestClock clock = new TestClock();

    @Override
    protected SharedLockStore store() {
        return new FileSharedLockStore(dir, clock);
    }

    /** Another instance on the same directory, as a second runtime or tool would open it. */
    @Override
    protected SharedLockStore sibling() {
        return new FileSharedLockStore(dir, clock);
    }

    @Override
    protected void passTime(Duration duration) {
        clock.advance(duration);
    }

    @Test
    void a_lock_outlives_the_store_that_took_it() {
        String token = locks().acquire("crawl-1", "out-dir", LEASE).orElseThrow();

        SharedLockStore reopened = new FileSharedLockStore(dir, clock);

        assertThat(reopened.acquire("crawl-1", "out-dir", LEASE)).isEmpty();
        assertThat(reopened.release("crawl-1", "out-dir", token)).isTrue();
    }

    @Test
    void a_damaged_lock_file_holds_nothing() throws IOException {
        locks().acquire("crawl-1", "out-dir", LEASE).orElseThrow();
        try (var files = Files.list(dir)) {
            for (Path file : files.filter(f -> f.toString().endsWith(".lock")).toList()) {
                Files.writeString(file, "half");
            }
        }

        assertThat(locks().heldUntil("crawl-1", "out-dir")).isEmpty();
        assertThat(locks().acquire("crawl-1", "out-dir", LEASE)).isPresent();
    }

    @Test
    void processes_on_one_directory_never_hold_the_lock_together() throws Exception {
        int processes = 4;
        Path journal = dir.resolve("journal.txt");
        List<Process> children = new ArrayList<>();
        for (int i = 0; i < processes; i++) {
            children.add(child("take-turns", "p" + i, journal.toString()));
        }
        for (Process child : children) {
            assertThat(child.waitFor(60, TimeUnit.SECONDS)).as("child finished").isTrue();
            assertThat(child.exitValue()).as(output(child)).isZero();
        }

        List<String> lines = Files.readAllLines(journal);
        assertThat(lines).hasSize(processes * FileLockChild.TURNS * 2);
        for (int i = 0; i < lines.size(); i += 2) {
            String who = lines.get(i).substring("enter ".length());
            assertThat(lines.get(i)).startsWith("enter ");
            assertThat(lines.get(i + 1)).as("line %d", i + 1).isEqualTo("exit " + who);
        }
    }

    @Test
    void a_lock_taken_by_another_process_holds_here_and_its_token_releases_it() throws Exception {
        Process child = child("take", "p0", "-");
        assertThat(child.waitFor(60, TimeUnit.SECONDS)).isTrue();
        String token = output(child).strip();
        assertThat(child.exitValue()).as(token).isZero();

        SharedLockStore here = new FileSharedLockStore(dir, Clock.systemUTC());
        assertThat(here.acquire(FileLockChild.ID, FileLockChild.KEY, LEASE)).isEmpty();
        assertThat(here.release(FileLockChild.ID, FileLockChild.KEY, "not-the-token")).isFalse();
        assertThat(here.release(FileLockChild.ID, FileLockChild.KEY, token)).isTrue();
        assertThat(here.acquire(FileLockChild.ID, FileLockChild.KEY, LEASE)).isPresent();
    }

    private Process child(String mode, String name, String journal) throws IOException {
        String java = Path.of(System.getProperty("java.home"), "bin", "java").toString();
        return new ProcessBuilder(java, "-cp", System.getProperty("java.class.path"),
                FileLockChild.class.getName(), mode, dir.toString(), name, journal)
                .redirectErrorStream(true)
                .start();
    }

    private static String output(Process process) throws IOException {
        try (var in = new BufferedReader(new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
            return String.join("\n", in.lines().toList());
        }
    }
}
