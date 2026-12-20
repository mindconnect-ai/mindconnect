package ai.mindconnect.user.port.in;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.user.domain.Preferences;

/**
 * Reading and writing what a user's screens remember, one scope a screen.
 *
 * <p>Changing one value is a merge, not a replace: a screen that remembers its folder does not forget the
 * sort order another part of it stored in the same scope. Bounded, because it is written from requests: at
 * most {@value #MAX_KEYS} keys a scope and {@value #MAX_VALUE} characters a value. Scopes and keys are
 * checked against {@link Preferences#SCOPE} and {@link Preferences#KEY}.
 */
public interface PreferenceService {

    int MAX_KEYS = 100;
    int MAX_VALUE = 4096;

    /** Everything the scope remembers; empty when it remembers nothing. */
    Preferences get(UserId userId, String scope);

    /** One value, if the scope has it. */
    Optional<String> get(UserId userId, String scope, String key);

    /** Sets one value; {@code null} removes it. */
    Preferences put(UserId userId, String scope, String key, String value);

    /**
     * Sets several values at once — a folder and the mailbox it is in, which mean nothing apart. A
     * {@code null} value removes its key; keys not named keep their value. Writes only when something changed.
     *
     * @throws IllegalArgumentException for a bad scope or key, a value over {@value #MAX_VALUE} characters,
     *                                  or a scope past {@value #MAX_KEYS} keys
     */
    Preferences merge(UserId userId, String scope, Map<String, String> change);

    /** Forgets the scope. */
    void clear(UserId userId, String scope);

    /** Every scope the user has something in — for an export, or a "forget everything". */
    List<Preferences> all(UserId userId);
}
