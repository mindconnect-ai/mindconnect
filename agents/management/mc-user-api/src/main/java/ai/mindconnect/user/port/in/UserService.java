package ai.mindconnect.user.port.in;

import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.user.domain.User;
import java.time.Duration;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Keeps the user records in step with who signs in. It is called on every
 * authenticated request that carries identity details — a browser login, a
 * bearer JWT — so it writes only when a detail changed or the recorded login
 * is older than {@link #LOGIN_RESOLUTION}: a busy API client must not turn
 * every call into a write.
 */
public interface UserService {

    /** How stale {@link User#lastLoginAt()} may get before a request records a new one. */
    Duration LOGIN_RESOLUTION = Duration.ofMinutes(5);

    /**
     * Creates the user on first sight, otherwise brings the stored details up
     * to date. A detail the provider did not send this time (null) keeps its
     * stored value.
     *
     * @return the user as stored after the call
     */
    User recordLogin(UserId id, String subject, String issuer, String displayName, String email);

    Optional<User> findUser(UserId id);

    /** Every user this installation has seen — for a screen that lists them, and for finding one by address. */
    List<User> getUsers();

    /**
     * Remembers the namespace {@code id} chose to work in. A user the
     * installation has not seen sign in yet gets a record for it.
     */
    void selectNamespace(UserId id, Namespace namespace);

    /** The namespace {@code id} last chose, if they ever chose one. */
    Optional<Namespace> activeNamespace(UserId id);

    /** Adds the variable {@code name} to {@code id}'s own, or replaces its value; the merge happens under the user's lock. */
    User putVariable(UserId id, String name, String value);

    /** Removes the variable {@code name} from {@code id}'s own; false when they had none of that name. */
    boolean removeVariable(UserId id, String name);

    /** The variables {@code id} keeps for themselves, as stored — empty for a user the installation does not know. */
    Map<String, String> environment(UserId id);

    /**
     * Sets the time zone {@code id} lives in — an IANA id such as
     * {@code Europe/Zurich}, stored as {@link ZoneId#getId()} normalises it —
     * or forgets it for {@code null} or blank, so the installation's default
     * applies again. A user the installation has not seen sign in yet gets a
     * record for it.
     *
     * @throws IllegalArgumentException when {@code timeZone} is not a zone id
     */
    User setTimeZone(UserId id, String timeZone);

    /**
     * Takes the zone the user's browser reports as theirs — once: a user who
     * has a zone keeps it, whether they chose it or a browser reported it
     * first. A zone that is no zone id is ignored. A user without a record is
     * left alone; the sign-in creates it.
     *
     * @return the zone the user has now, if any
     */
    Optional<String> adoptTimeZone(UserId id, String browserZone);

    /** The zone {@code id} chose or their browser reported, if any. */
    Optional<String> timeZone(UserId id);
}
