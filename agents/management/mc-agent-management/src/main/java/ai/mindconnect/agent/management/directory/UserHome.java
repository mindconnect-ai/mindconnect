package ai.mindconnect.agent.management.directory;


import ai.mindconnect.common.TestOnly;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

import ai.mindconnect.agent.session.directory.UserPath;

/**
 * A user's directory on the server — the one place their sessions, uploads
 * and, by default, their working directories live. Configured as a path
 * template with {@value UserPath#USER_PLACEHOLDER} in it
 * ({@code mindconnect.users.home}, by default {@code <data-dir>/<namespace>/home/{user}});
 * a user's home is created the first time it is asked for.
 *
 * <pre>
 * &lt;home&gt;/                    the user's directory — also the default root a working directory must lie under
 *   sessions/&lt;session-id&gt;/    a session's own directory: its working directory unless it chose another
 *     uploads/                the files attached to the session, as the file tools can read them
 * </pre>
 *
 * <p>A runtime without one — the CLI on the user's own machine, an
 * embedding that never set a data directory — answers empty everywhere, and
 * a session then simply has no directory of its own.
 */
public final class UserHome {

    /** The template, asked for on every use: a host serving many namespaces answers per namespace. */
    private final java.util.function.Supplier<String> template;

    private UserHome(java.util.function.Supplier<String> template) {
        this.template = template;
    }

    /** A home under {@code template} — a path with {@code {user}} in it; {@code null} or blank for none. */
    public static UserHome of(String template) {
        if (template == null || template.isBlank()) return none();
        String t = template.trim();
        if (!t.contains(UserPath.USER_PLACEHOLDER)) {
            throw new IllegalArgumentException("A users' home needs " + UserPath.USER_PLACEHOLDER
                    + " in it, so every user gets one of their own: " + t);
        }
        return new UserHome(() -> t);
    }

    /** The conventional home under a namespace's data directory: {@code <dataDir>/home/{user}}. */
    @TestOnly
    public static UserHome under(Path dataDir) {
        return dataDir == null ? none()
                : of(dataDir.resolve("home").resolve(UserPath.USER_PLACEHOLDER).toString());
    }

    /**
     * The conventional home under whatever data directory {@code dataDir} answers
     * at the time of use — a server serving many namespaces answers with the one
     * the current request works in, so every namespace has its own homes.
     */
    public static UserHome underCurrent(java.util.function.Supplier<Path> dataDir) {
        return new UserHome(() -> {
            Path dir = dataDir.get();
            return dir == null ? null : dir.resolve("home").resolve(UserPath.USER_PLACEHOLDER).toString();
        });
    }

    /** No home for anyone. */
    public static UserHome none() {
        return new UserHome(() -> null);
    }

    @TestOnly
    public boolean isConfigured() {
        return template.get() != null;
    }

    /** The template as configured, {@code {user}} and all; {@code null} when none. */
    public String template() {
        return template.get();
    }

    /** The user's home, created on first use; empty without one. */
    public Optional<Path> homeOf(String userId) {
        Path home = homePath(userId);
        return home == null ? Optional.empty() : Optional.of(ensure(home));
    }

    /** A session's own directory under the user's home, created on first use; empty without a home. */
    public Optional<Path> sessionDirOf(String userId, String sessionId) {
        if (sessionId == null) return Optional.empty();
        return homeOf(userId).map(home -> ensure(home.resolve("sessions").resolve(sessionId)));
    }

    /**
     * A session's own directory as it would be, without creating anything —
     * for telling a directory the session chose apart from the one it was
     * given. Empty without a home.
     */
    public Optional<Path> existingSessionDirOf(String userId, String sessionId) {
        Path home = homePath(userId);
        if (home == null || sessionId == null) return Optional.empty();
        Path dir = home.resolve("sessions").resolve(sessionId);
        return Files.isDirectory(dir) ? Optional.of(real(dir)) : Optional.empty();
    }

    /** Where a session's attached files are put for the file tools to read, created on first use. */
    public Optional<Path> uploadsDirOf(String userId, String sessionId) {
        return sessionDirOf(userId, sessionId).map(dir -> ensure(dir.resolve("uploads")));
    }

    /** The user's home as a path, nothing created; {@code null} without a home or a user. */
    private Path homePath(String userId) {
        String template = template();
        if (template == null || userId == null || userId.isBlank()) return null;
        return UserPath.expand(template.replace(UserPath.USER_PLACEHOLDER,
                UserPath.pathSafe(userId))).toAbsolutePath().normalize();
    }

    private static Path ensure(Path dir) {
        try {
            Files.createDirectories(dir);
        } catch (IOException e) {
            throw new IllegalStateException("Cannot create " + dir + ": " + e.getMessage(), e);
        }
        return real(dir);
    }

    /** Real path — the form the working-dir policy answers in, so the two compare equal. */
    private static Path real(Path dir) {
        try {
            return dir.toRealPath();
        } catch (IOException e) {
            return dir;
        }
    }
}
