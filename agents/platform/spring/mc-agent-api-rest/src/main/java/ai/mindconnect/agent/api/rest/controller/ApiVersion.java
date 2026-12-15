package ai.mindconnect.agent.api.rest.controller;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.Properties;

/**
 * Which REST protocol a server speaks, as {@code GET /api/version} answers it, before a client signs in.
 *
 * <p>{@link #API} rises by one with every release that breaks the REST or SSE API for an existing client: a path,
 * a field or a frame removed or renamed, a meaning changed. Whoever makes such a change raises it here and says so
 * in the changelog's "Upgrade — REST and SSE" note. Adding something leaves it as it is. 0.8.4 and earlier, which
 * have no such endpoint, count as 1.
 *
 * <p>{@code version} is the SDK version this module was built as, read from a resource Maven fills in; where the
 * resource is not filled in — a run from an IDE that skips Maven's resource filtering — it is {@link #UNKNOWN}.
 *
 * @param version the server's build version
 * @param api     the protocol's number, {@link #API}
 */
public record ApiVersion(String version, int api) {

    /** The REST and SSE protocol this build speaks. */
    public static final int API = 2;

    static final String UNKNOWN = "unknown";

    private static final ApiVersion CURRENT = new ApiVersion(buildVersion(), API);

    public static ApiVersion current() {
        return CURRENT;
    }

    private static String buildVersion() {
        try (InputStream in = ApiVersion.class.getResourceAsStream("api-version.properties")) {
            if (in == null) {
                return UNKNOWN;
            }
            Properties properties = new Properties();
            properties.load(in);
            String version = properties.getProperty("version", "").strip();
            return version.isEmpty() || version.contains("${") ? UNKNOWN : version;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
