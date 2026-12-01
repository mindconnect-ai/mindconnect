package ai.mindconnect.agent.tools.code;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

import ai.mindconnect.common.util.ContainerRuntime;

/**
 * Thin wrapper around a docker-CLI-compatible container binary: talking to the
 * CLI instead of the Docker Engine API keeps the backend swappable between
 * docker, podman and nerdctl.
 */
public final class ContainerCli {

    /** Outcome of one CLI invocation. {@code exitCode} is -1 when timed out. */
    public record Result(int exitCode, String stdout, String stderr, boolean timedOut) {
        public boolean ok() { return !timedOut && exitCode == 0; }
    }

    /** Captured output is capped; container logs can be arbitrarily large. */
    private static final int MAX_CAPTURED_CHARS = 64_000;

    private final String binary;

    private ContainerCli(String binary) {
        this.binary = binary;
    }

    public String binary() {
        return binary;
    }

    /** The container binary {@link ContainerRuntime#detect} finds; empty when nothing answers. */
    public static Optional<ContainerCli> detect(String configured) {
        return ContainerRuntime.detect(configured).map(ContainerCli::new);
    }

    /**
     * Runs {@code <binary> args...}, optionally feeding {@code stdin}, and
     * captures both output streams (capped). On timeout the process is killed
     * and the result is marked {@code timedOut} — the caller decides what
     * that means for the container.
     */
    public Result run(Duration timeout, String stdin, String... args) {
        List<String> command = new ArrayList<>(args.length + 1);
        command.add(binary);
        command.addAll(List.of(args));
        try {
            Process process = new ProcessBuilder(command).start();
            StringBuilder out = new StringBuilder();
            StringBuilder err = new StringBuilder();
            Thread outReader = Thread.startVirtualThread(() -> capture(process.getInputStream(), out));
            Thread errReader = Thread.startVirtualThread(() -> capture(process.getErrorStream(), err));
            writeStdin(process, stdin);
            boolean finished = process.waitFor(timeout.toMillis(), TimeUnit.MILLISECONDS);
            if (!finished) {
                process.destroyForcibly();
                process.waitFor(5, TimeUnit.SECONDS);
            }
            outReader.join(Duration.ofSeconds(2).toMillis());
            errReader.join(Duration.ofSeconds(2).toMillis());
            return new Result(finished ? process.exitValue() : -1, out.toString(), err.toString(), !finished);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while running " + binary, e);
        }
    }

    private static void writeStdin(Process process, String stdin) {
        // A dead process yields a broken pipe here; the exit code and stderr
        // already tell that story, so the write failure itself is noise.
        try (Writer writer = process.outputWriter(StandardCharsets.UTF_8)) {
            if (stdin != null) {
                writer.write(stdin);
            }
        } catch (IOException ignored) {
        }
    }

    private static void capture(InputStream in, StringBuilder sink) {
        try (var reader = new InputStreamReader(in, StandardCharsets.UTF_8)) {
            char[] buf = new char[8192];
            int n;
            while ((n = reader.read(buf)) >= 0) {
                int room = MAX_CAPTURED_CHARS - sink.length();
                if (room > 0) {
                    sink.append(buf, 0, Math.min(n, room));
                }
                // Keep draining past the cap so the process never blocks on a
                // full pipe; the extra output is simply dropped.
            }
        } catch (IOException ignored) {
        }
    }
}
