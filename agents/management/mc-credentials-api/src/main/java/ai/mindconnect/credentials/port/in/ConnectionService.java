package ai.mindconnect.credentials.port.in;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.tool.domain.ConnectionSpec;
import ai.mindconnect.agent.tool.domain.ConnectionTest;
import ai.mindconnect.agent.tool.port.out.ConnectionTester;
import ai.mindconnect.credentials.domain.Connection;
import ai.mindconnect.credentials.domain.ConnectionId;
import ai.mindconnect.credentials.domain.ConnectionState;
import ai.mindconnect.credentials.domain.UserCredentials;
import ai.mindconnect.schema.Schema;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Attaching, reading and detaching a user's accounts.
 *
 * <p>Three rules live here rather than in the UI, because a second caller —
 * an OAuth callback, an import — has to follow them too:
 *
 * <ol>
 *   <li><b>Exactly one default per (user, provider).</b> The first connection
 *       becomes it; making another the default takes it off the old one;
 *       removing the default promotes the next.</li>
 *   <li><b>Keys are unique per (user, provider) and never change.</b> A second
 *       "Arbeit" becomes {@code arbeit-2} rather than overwriting the first —
 *       a tool call or a pinned parameter that names {@code arbeit} must keep
 *       meaning the same account.</li>
 *   <li><b>A blank secret means "leave it".</b> A password is never shown
 *       again, so the edit form comes back with an empty field; taking that
 *       literally would wipe the credential on every rename.</li>
 * </ol>
 *
 * <p>Changing a user's connections is read-modify-write across several
 * records, so it happens under a lock per user, as {@code UserService} does.
 *
 * <p>What the installed tools ask a user to connect, and how they test a
 * connection, is read from the tool registry; without one nothing is asked
 * for and nothing can be tested.
 */
public interface ConnectionService {

    /** What {@code userId} has attached for {@code provider} — the default first, then by label. */
    List<Connection> getConnections(UserId userId, String provider);

    /**
     * The connection a call should use: the one named by {@code key}, or the
     * user's default for that provider when {@code key} is null or blank.
     * Empty when the user has none — which is not an error here, but the
     * sentence a tool result has to carry.
     */
    Optional<Connection> resolve(UserId userId, String provider, String key);

    Optional<Connection> find(UserId userId, ConnectionId id);

    /**
     * Attaches a new account.
     *
     * @param values       everything the form produced, secrets included
     * @param secretFields which of those names the provider's schema marked secret
     */
    Connection add(UserId userId, String provider, String label,
                          Map<String, String> values, Set<String> secretFields);

    /**
     * Attaches an account whose credentials somebody else produced — the
     * token an OAuth callback came back with. The same rules as {@link #add}:
     * a unique key, the first one becomes the default.
     *
     * @param label what to call it; the user can rename it afterwards, which
     *              is safe because the key is fixed here and never changes
     */
    Connection attach(UserId userId, String provider, String label,
                             UserCredentials credentials, Map<String, String> settings);

    /**
     * Replaces just the credentials — a refreshed token, or the one a second
     * sign-in brought — and puts the connection back in service, since what
     * was refused was the old ones. Not {@link #update}: that is the edit
     * form, and a refresh must not touch a label, a key or a setting somebody
     * changed in between. The stored record is read again under the user's
     * lock, so a rename that lands while the token endpoint was being asked
     * is not written over.
     */
    Connection replaceCredentials(ConnectionId id, UserCredentials credentials);

    /**
     * Replaces the values of an existing connection; a blank secret keeps the
     * stored one.
     *
     * <p>A connection whose credentials the form did not produce — an OAuth
     * token from a sign-in — keeps them whatever the form says: the form has
     * no field that could carry a token, so taking it literally would sign the
     * user out on every rename. Its stored settings stay too, the app
     * registration it was made through among them, and only what the form
     * fills in on top of them changes.
     */
    Optional<Connection> update(UserId userId, ConnectionId id, String label,
                                       Map<String, String> values, Set<String> secretFields);

    /**
     * Gives an existing connection a new name and nothing else — the
     * credentials stay whatever they are, OAuth tokens included. Empty when
     * it is not theirs; a blank name changes nothing.
     */
    Optional<Connection> rename(UserId userId, ConnectionId id, String label);

    /** Makes {@code id} the user's default for its provider; false when it is not theirs. */
    boolean setDefault(UserId userId, ConnectionId id);

    /** Detaches it, promoting the next one when the default goes; false when it is not theirs. */
    boolean remove(UserId userId, ConnectionId id);

    /**
     * Records that a use was refused — a changed password, a revoked app — so
     * the list can say why instead of every call failing the same way.
     */
    void markUnusable(ConnectionId id, ConnectionState state, String detail);

    /** Puts a connection back in service — a corrected password, a refreshed token. */
    void markUsable(ConnectionId id);

    /** What the installed tools ask a user to connect, one spec per provider; empty without tools. */
    List<ConnectionSpec> getConnectionSpecs();

    /** The spec of {@code provider}, if an installed tool asks for it. */
    Optional<ConnectionSpec> findConnectionSpec(String provider);

    /** The tester the tools of {@code provider} offer, if any. */
    Optional<ConnectionTester> findConnectionTester(String provider);

    /**
     * Tests the connection {@code id} of {@code userId} with its provider's tester, a signed-in one
     * renewed first, and records the verdict on it: usable again, or unusable with the reason. A
     * tester that throws is a failed test. Empty when it is not theirs or the provider offers no test.
     */
    Optional<ConnectionTest> test(UserId userId, ConnectionId id);

    /**
     * Keeps {@code userId}'s "still to connect" notices in step with what they attached: one notice
     * per provider the installed tools ask for and they have nothing attached for, sending them to
     * {@code connectHref}; the notices of what they attached since are cleared, so the same gap coming
     * back later raises a fresh one. Never fails: an error is logged and counts as nothing raised.
     *
     * @return how many notices were raised
     */
    int updateSetupNotices(UserId userId, String connectHref);

    /** The fields of {@code schema} that hold a secret, to be stored encrypted. */
    static Set<String> secretFields(Schema schema) {
        if (schema == null || schema.getProperties() == null) {
            return Set.of();
        }
        Set<String> secrets = new LinkedHashSet<>();
        schema.getProperties().forEach((name, property) -> {
            if (property.getFormat() == Schema.Format.PASSWORD) secrets.add(name);
        });
        return secrets;
    }
}
