package ai.mindconnect.agent.session.directory;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.regex.Pattern;

/**
 * A path as configured for every user at once: {@code ~} for the home of the account, and
 * {@link #USER_PLACEHOLDER} for the directory of one user, filled with the user id as one segment.
 * The user's skills, home and working-directory root are configured this way.
 */
public final class UserPath {

    /** The placeholder a per-user template carries. */
    public static final String USER_PLACEHOLDER = "{user}";

    /** An id that is one path segment as it is: letters, digits, dot, dash and underscore, no leading dot. */
    private static final Pattern SAFE_ID = Pattern.compile("[A-Za-z0-9_-][A-Za-z0-9._-]*");

    private UserPath() {
    }

    /** The path with a leading {@code ~} or {@code $HOME} standing for the account's home. */
    public static Path expand(String path) {
        String home = System.getProperty("user.home");
        if (path.equals("~") || path.equals("$HOME")) return Path.of(home);
        if (path.startsWith("~/")) return Path.of(home, path.substring(2));
        if (path.startsWith("$HOME/")) return Path.of(home, path.substring("$HOME/".length()));
        return Path.of(path);
    }

    /**
     * A user id as one path segment — a different one for every id, since
     * the segment names the user's home and root. An id that is safe as it
     * is ({@link #SAFE_ID}) stays as it is, so an existing home keeps its
     * directory. Any other id has everything but letters, digits, dot, dash
     * and underscore replaced by an underscore, a leading dot too, and gets
     * {@code +} and the first ten hex digits of its SHA-256 appended.
     * Without that suffix {@code alice@example.com} and
     * {@code alice_example.com} would share a home, and with it each other's
     * sessions; a {@code +} never occurs in a safe id, so a replaced id
     * cannot meet a safe one either.
     */
    public static String pathSafe(String userId) {
        if (SAFE_ID.matcher(userId).matches()) return userId;
        String safe = userId.trim().replaceAll("[^A-Za-z0-9._-]", "_");
        while (safe.startsWith(".")) safe = "_" + safe.substring(1);
        if (safe.isEmpty()) safe = "_";
        return safe + "+" + digest(userId);
    }

    /** The first ten hex digits of the id's SHA-256. */
    private static String digest(String userId) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(userId.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash, 0, 5);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is not available", e);
        }
    }
}
