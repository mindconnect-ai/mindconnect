package ai.mindconnect.credentials.domain;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.tool.domain.ToolConnection;

import java.time.Instant;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * One account a user has attached to this installation — their mailbox, their
 * calendar, their tracker.
 *
 * <p>What a tool can do is the installation's business, whose account it does
 * it with is the user's. A user may hold several connections of one provider,
 * which is why this is not keyed {@code (user, provider)}.
 *
 * <p>{@link #key()} is what a tool call and a pinned parameter name, fixed once
 * derived from the label; {@link #label()} may be renamed at will, so a rename
 * never breaks a stored reference. A field the provider's {@code Schema} marks
 * {@code Format.PASSWORD} lands in {@link #credentials()}, encrypted at rest;
 * every other in {@link #settings()}.
 *
 * @param userId      whose account it is. Installation-wide: a connection
 *                    follows the person, not the namespace they happen to work in
 * @param provider    what it connects to — {@code "email"}, {@code "microsoft"}.
 *                    Matches {@code ConnectionSpec.provider}, not the tool group
 * @param key         stable, lowercase: {@code "arbeit"}
 * @param label       what the user called it: {@code "Arbeit"}
 * @param state       whether it can still be used
 * @param stateDetail why it is not usable, for the list; null while connected
 * @param credentials the secret half; null only for a provider that has none
 * @param settings    the readable half — host, port, folder. Never null
 * @param isDefault   the one a call takes when it names none. Exactly one per
 *                    (user, provider), enforced by {@code ConnectionService}
 */
public record Connection(
        ConnectionId id,
        UserId userId,
        String provider,
        String key,
        String label,
        ConnectionState state,
        String stateDetail,
        UserCredentials credentials,
        Map<String, String> settings,
        boolean isDefault,
        Instant createdAt,
        Instant updatedAt
) implements ToolConnection {

    /** What a key may look like: lowercase letters, digits, {@code -} and {@code _}. */
    public static final Pattern KEY = Pattern.compile("[a-z0-9][a-z0-9_-]*");

    public Connection {
        Objects.requireNonNull(id, "A connection needs an id");
        Objects.requireNonNull(userId, "A connection needs a user");
        requireText(provider, "provider");
        requireText(key, "key");
        if (!KEY.matcher(key).matches()) {
            throw new IllegalArgumentException(
                    "'" + key + "' is not a connection key: lowercase letters, digits, '-' and '_'");
        }
        if (label == null || label.isBlank()) label = key;
        if (state == null) state = ConnectionState.CONNECTED;
        settings = settings == null ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(settings));
    }

    /**
     * A freshly attached connection: connected, not the default, labelled with
     * its key, without credentials or settings, created and updated
     * {@code now}, with a random id.
     *
     * <pre>{@code
     * Connection.of(userId, "email", "arbeit", now)
     *         .withLabel("Arbeit").withCredentials(credentials).withSettings(settings).withDefault(true);
     * }</pre>
     */
    public static Connection of(UserId userId, String provider, String key, Instant now) {
        return new Connection(ConnectionId.random(), userId, provider, key, null,
                ConnectionState.CONNECTED, null, null, Map.of(), false, now, now);
    }

    /**
     * The value of one field, wherever the schema put it: the readable
     * settings first, then the secrets. A tool asks for {@code "password"} and
     * gets it without knowing that it lives on the encrypted side. An OAuth
     * connection answers {@value #ACCESS_TOKEN} with its token.
     */
    @Override
    public String value(String field) {
        String plain = settings.get(field);
        if (plain != null) return plain;
        if (credentials instanceof OAuth2UserCreds oauth) {
            return ACCESS_TOKEN.equals(field) ? oauth.accessToken() : null;
        }
        return credentials instanceof FormCreds form ? form.get(field) : null;
    }

    /** The field an OAuth connection's access token is read under. */
    public static final String ACCESS_TOKEN = "accessToken";

    /** True while the connection is usable as far as anybody knows. */
    @Override
    public boolean usable() {
        return state == ConnectionState.CONNECTED;
    }

    /** What the user called it; {@code null} or blank shows the key. */
    public Connection withLabel(String label) {
        return new Connection(id, userId, provider, key, label, state, stateDetail,
                credentials, settings, isDefault, createdAt, updatedAt);
    }

    /** Whether it is the one a call takes when it names none. */
    public Connection withDefault(boolean isDefault) {
        return new Connection(id, userId, provider, key, label, state, stateDetail,
                credentials, settings, isDefault, createdAt, updatedAt);
    }

    /** The secret half; {@code null} for a provider that has none. */
    public Connection withCredentials(UserCredentials credentials) {
        return new Connection(id, userId, provider, key, label, state, stateDetail,
                credentials, settings, isDefault, createdAt, updatedAt);
    }

    /** The readable half; {@code null} is none. */
    public Connection withSettings(Map<String, String> settings) {
        return new Connection(id, userId, provider, key, label, state, stateDetail,
                credentials, settings, isDefault, createdAt, updatedAt);
    }

    /** Whether it can be used, and why not; the reason is {@code null} while connected. */
    public Connection withState(ConnectionState state, String stateDetail) {
        return new Connection(id, userId, provider, key, label, state, stateDetail,
                credentials, settings, isDefault, createdAt, updatedAt);
    }

    /** When it was last changed; no other {@code with…} method touches it. */
    public Connection withUpdatedAt(Instant updatedAt) {
        return new Connection(id, userId, provider, key, label, state, stateDetail,
                credentials, settings, isDefault, createdAt, updatedAt);
    }

    /**
     * A key derived from what the user typed: lowercased, spaces and anything
     * else reduced to {@code -}. Blank input, or input that reduces to
     * nothing, falls back to {@code "default"} — a key is required and a form
     * should not refuse somebody for calling their mailbox "📮".
     */
    public static String keyFrom(String label) {
        if (label == null) return "default";
        String key = label.toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9_-]+", "-")
                .replaceAll("^-+|-+$", "");
        return key.isEmpty() ? "default" : key;
    }

    private static void requireText(String value, String what) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("A connection needs a " + what);
        }
    }

    /** Never the credentials. */
    @Override
    public String toString() {
        return "Connection[" + provider + "/" + key + " of " + userId.value() + ", " + state + "]";
    }
}
