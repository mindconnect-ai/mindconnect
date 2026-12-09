package ai.mindconnect.common.util;

import java.io.IOException;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

/**
 * Finds a docker-CLI-compatible container binary on this machine. {@code auto} (or blank) probes
 * podman first, as it is daemonless and rootless, then docker; any other value is taken as the
 * binary name or path to probe.
 */
public final class ContainerRuntime {

    private static final Duration PROBE_TIMEOUT = Duration.ofSeconds(5);

    private ContainerRuntime() {
    }

    /**
     * The first binary that answers {@code --version}; empty when none does, which makes what needs
     * containers unavailable rather than broken.
     */
    public static Optional<String> detect(String configured) {
        List<String> candidates = configured == null || configured.isBlank() || "auto".equals(configured)
                ? List.of("podman", "docker")
                : List.of(configured);
        return candidates.stream().filter(ContainerRuntime::answersVersion).findFirst();
    }

    private static boolean answersVersion(String binary) {
        Process process = null;
        try {
            process = new ProcessBuilder(binary, "--version")
                    .redirectErrorStream(true)
                    .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                    .start();
            if (!process.waitFor(PROBE_TIMEOUT.toMillis(), TimeUnit.MILLISECONDS)) {
                return false;
            }
            return process.exitValue() == 0;
        } catch (IOException e) {
            return false;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        } finally {
            if (process != null && process.isAlive()) {
                process.destroyForcibly();
            }
        }
    }
}
