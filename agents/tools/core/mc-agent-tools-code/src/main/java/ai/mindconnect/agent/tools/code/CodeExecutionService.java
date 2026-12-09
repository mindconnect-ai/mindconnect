package ai.mindconnect.agent.tools.code;

import ai.mindconnect.agent.loop.domain.SessionDirectories;
import ai.mindconnect.agent.tool.domain.FileRoots;
import ai.mindconnect.agent.tools.code.CodeLanguages.CodeLanguage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Session-scoped container execution: the first call for a (session, language)
 * pair starts a long-lived idle container, every further call is a plain
 * {@code exec} into it, for warm-start latency without a container pool; files
 * and installed packages survive between calls.
 *
 * <p>Isolation per container: network {@code none} unless the binding opts into
 * {@code bridge}, memory/cpu limits, and mounts of the chat's own directories
 * ({@link #mountable}) plus at most an operator's {@link HostMount}. Every
 * container carries a label so ones left by a crashed run are removed at startup.
 */
public final class CodeExecutionService implements AutoCloseable {

    /** Label stamped on every container this service starts. */
    static final String LABEL = "ai.mindconnect.code-exec";

    public record Settings(String memory, String cpus, Duration execTimeout,
                           Duration idleTimeout, Path scratchRoot) {
        public static Settings defaults(Path scratchRoot) {
            return new Settings("512m", "1", Duration.ofSeconds(60), Duration.ofMinutes(10), scratchRoot);
        }
    }

    public record ExecResult(int exitCode, String stdout, String stderr, boolean timedOut, long tookMs) {}

    private static final Logger log = LoggerFactory.getLogger(CodeExecutionService.class);

    /** Generous ceiling for container lifecycle commands (image pull included). */
    private static final Duration LIFECYCLE_TIMEOUT = Duration.ofMinutes(5);

    private static final class Session {
        final String containerId;
        volatile long lastUsedMs;

        Session(String containerId) {
            this.containerId = containerId;
            this.lastUsedMs = System.currentTimeMillis();
        }
    }

    private final ContainerCli cli;
    private final Settings settings;
    private final Map<String, Session> sessions = new ConcurrentHashMap<>();
    private final ScheduledExecutorService reaper;

    /** The limits every container runs under — the tool states them to the model. */
    public Settings settings() {
        return settings;
    }

    public CodeExecutionService(ContainerCli cli, Settings settings) {
        this.cli = cli;
        this.settings = settings;
        removeStaleContainers();
        this.reaper = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "code-exec-reaper");
            t.setDaemon(true);
            return t;
        });
        this.reaper.scheduleAtFixedRate(this::reapIdle, 1, 1, TimeUnit.MINUTES);
    }

    /**
     * Runs {@code code} in the session's container for {@code language},
     * creating the container on first use. {@code network} is a container
     * network mode ({@code none} or {@code bridge}) — part of the session key,
     * because it is fixed at container creation. A timed-out execution kills
     * the container (the runaway process would otherwise keep burning its CPU
     * budget); the next call starts fresh.
     */
    public ExecResult execute(String sessionKey, CodeLanguage language, String network,
                              HostMount mount, String code) {
        return execute(sessionKey, language, network, mount, SessionDirectories.NONE, code);
    }

    /**
     * Same, in the chat's directories: each mounted writable under its host
     * path, the working directory also as {@code /workspace}. Without a
     * working directory {@code /workspace} is a session-private scratch
     * directory.
     */
    public ExecResult execute(String sessionKey, CodeLanguage language, String network,
                              HostMount mount, SessionDirectories dirs, String code) {
        SessionDirectories mounted = mountable(dirs == null ? SessionDirectories.NONE : dirs);
        // The mounts join the key for the same reason the network does: they are
        // fixed when the container starts, so two bindings that disagree about
        // them — or a chat that changed its directories — must not end up in one
        // container.
        String key = sessionKey + ":" + language.name() + ":" + network + ":" + HostMount.key(mount)
                + ":" + key(mounted);
        Session session = sessions.computeIfAbsent(key, k -> start(sessionKey, language, network, mount, mounted));
        long begin = System.currentTimeMillis();
        ContainerCli.Result result = exec(session, language, code);
        if (containerGone(result)) {
            // Removed behind our back (manual prune, engine restart) — one retry
            // with a fresh container.
            sessions.remove(key, session);
            session = sessions.computeIfAbsent(key, k -> start(sessionKey, language, network, mount, mounted));
            begin = System.currentTimeMillis();
            result = exec(session, language, code);
        }
        long took = System.currentTimeMillis() - begin;
        session.lastUsedMs = System.currentTimeMillis();
        if (result.timedOut()) {
            sessions.remove(key, session);
            remove(session.containerId);
        }
        return new ExecResult(result.exitCode(), result.stdout(), result.stderr(), result.timedOut(), took);
    }

    private ContainerCli.Result exec(Session session, CodeLanguage language, String code) {
        List<String> args = new ArrayList<>(List.of("exec", "-i", session.containerId));
        args.addAll(language.command());
        return cli.run(settings.execTimeout(), code, args.toArray(String[]::new));
    }

    private Session start(String sessionKey, CodeLanguage language, String network, HostMount mount,
                          SessionDirectories dirs) {
        Path workspace = dirs.workingDirectory().orElseGet(() -> scratchDir(sessionKey));
        String workdir = dirs.workingDirectory().orElse(FileRoots.WORKSPACE).toString();
        List<String> args = new ArrayList<>(List.of(
                "run", "-d",
                "--label", LABEL + "=1",
                "--network", network,
                "--memory", settings.memory(),
                "--cpus", settings.cpus(),
                "--workdir", workdir,
                "-v", workspace.toAbsolutePath() + ":" + FileRoots.WORKSPACE));
        // Under their own paths too, so a path is the same inside and out.
        for (Path dir : all(dirs)) {
            args.add("-v");
            args.add(dir + ":" + dir);
        }
        if (mount != null) {
            args.add("-v");
            args.add(mount.dir().toAbsolutePath() + ":" + HostMount.MOUNT_POINT
                    + (mount.readOnly() ? ":ro" : ""));
        }
        args.add(language.image());
        // Portable idle keep-alive: busybox sleep has no "infinity".
        args.add("sleep");
        args.add("2147483647");
        ContainerCli.Result result = cli.run(LIFECYCLE_TIMEOUT, null, args.toArray(String[]::new));
        if (!result.ok()) {
            throw new IllegalStateException("Could not start " + language.name() + " container ("
                    + cli.binary() + " run failed): " + result.stderr().trim());
        }
        String containerId = result.stdout().trim();
        log.info("Started code-exec container {} ({} / {} / workspace {}{}{})", shortId(containerId), sessionKey,
                language.name(), workspace, dirs.additionalDirectories().isEmpty() ? "" : " / dirs " + dirs.additionalDirectories(),
                mount == null ? "" : " / mount " + mount.describe());
        return new Session(containerId);
    }

    /**
     * The chat's directories as a container can mount them, normalised: a directory that is gone,
     * the file system root and the container's own system trees ({@code /proc}, {@code /sys},
     * {@code /dev}) are left out — mounting over them would break the container, not open it.
     * Unlike a {@link HostMount} these are not an operator's hole in the isolation but the
     * directories the session already works in, which the other tools may write too.
     */
    static SessionDirectories mountable(SessionDirectories dirs) {
        Optional<Path> working = dirs.workingDirectory().filter(CodeExecutionService::usable)
                .map(dir -> dir.toAbsolutePath().normalize());
        List<Path> kept = new ArrayList<>();
        for (Path dir : dirs.additionalDirectories()) {
            if (!usable(dir)) continue;
            Path normalized = dir.toAbsolutePath().normalize();
            if (!working.equals(Optional.of(normalized)) && !kept.contains(normalized)) kept.add(normalized);
        }
        return new SessionDirectories(working, kept);
    }

    /** Every directory mounted under its host path: the working directory first. */
    private static List<Path> all(SessionDirectories dirs) {
        List<Path> all = new ArrayList<>();
        dirs.workingDirectory().ifPresent(all::add);
        all.addAll(dirs.additionalDirectories());
        return all;
    }

    /**
     * Part of the container's session key: mounts are fixed when a container
     * starts, so a chat that changed its directories needs a new one.
     */
    private static String key(SessionDirectories dirs) {
        List<Path> all = all(dirs);
        return all.isEmpty() ? "-" : all.toString();
    }

    private static final List<String> SYSTEM_TREES = List.of("/proc", "/sys", "/dev");

    private static boolean usable(Path dir) {
        if (dir == null || !Files.isDirectory(dir)) return false;
        Path absolute = dir.toAbsolutePath().normalize();
        if (absolute.getParent() == null) return false;
        String value = absolute.toString().replace('\\', '/');
        return SYSTEM_TREES.stream().noneMatch(tree -> value.equals(tree) || value.startsWith(tree + "/"));
    }

    private Path scratchDir(String sessionKey) {
        Path dir = settings.scratchRoot().resolve(sessionKey);
        try {
            Files.createDirectories(dir);
        } catch (IOException e) {
            throw new IllegalStateException("Could not create code-exec scratch dir " + dir, e);
        }
        return dir;
    }

    private static boolean containerGone(ContainerCli.Result result) {
        if (result.ok() || result.timedOut()) {
            return false;
        }
        String stderr = result.stderr().toLowerCase(Locale.ROOT);
        return stderr.contains("no such container") || stderr.contains("is not running")
                || stderr.contains("container state improper");
    }

    /** Kills sessions whose last use is older than the idle timeout. */
    void reapIdle() {
        long cutoff = System.currentTimeMillis() - settings.idleTimeout().toMillis();
        sessions.forEach((key, session) -> {
            if (session.lastUsedMs < cutoff && sessions.remove(key, session)) {
                log.info("Reaping idle code-exec container {}", shortId(session.containerId));
                remove(session.containerId);
            }
        });
    }

    /** Containers left over from a crashed previous run, found by label. */
    private void removeStaleContainers() {
        try {
            ContainerCli.Result result = cli.run(Duration.ofSeconds(30), null,
                    "ps", "-aq", "--filter", "label=" + LABEL);
            for (String id : result.stdout().split("\\R")) {
                if (!id.isBlank()) {
                    log.info("Removing stale code-exec container {}", shortId(id.trim()));
                    remove(id.trim());
                }
            }
        } catch (RuntimeException e) {
            log.warn("Stale code-exec container cleanup failed: {}", e.toString());
        }
    }

    private void remove(String containerId) {
        try {
            cli.run(Duration.ofSeconds(30), null, "rm", "-f", containerId);
        } catch (RuntimeException e) {
            log.warn("Could not remove code-exec container {}: {}", shortId(containerId), e.toString());
        }
    }

    private static String shortId(String containerId) {
        return containerId.length() > 12 ? containerId.substring(0, 12) : containerId;
    }

    @Override
    public void close() {
        reaper.shutdownNow();
        sessions.forEach((key, session) -> remove(session.containerId));
        sessions.clear();
    }
}
