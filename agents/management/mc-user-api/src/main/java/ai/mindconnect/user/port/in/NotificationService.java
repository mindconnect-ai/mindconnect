package ai.mindconnect.user.port.in;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.user.domain.Notification;
import ai.mindconnect.user.domain.NotificationId;
import java.util.Collection;
import java.util.List;

/**
 * Raising, reading and putting away a user's notifications.
 *
 * <p>The whole point is {@code raise}: a check that runs on every sign-in
 * says the same thing every time, and the user must see it once, not once per
 * sign-in. A draft with a {@link Notification#key() key} therefore collapses
 * onto the entry that is already open for that key, and a draft whose key the
 * user has <em>dismissed</em> raises nothing at all — they said they know.
 * {@link #resolve} is the other half: when the condition goes away, the entry
 * goes with it, and a later recurrence can raise a fresh one.
 *
 * <p>Changing one user's list is read-modify-write, so it happens under a lock
 * per user, as {@link UserService} does with the user record.
 */
public interface NotificationService {

    /** {@code raise} for a whole round of checks; returns what was actually new. */
    List<Notification> raiseAll(UserId userId, List<Notification.Draft> drafts);

    /**
     * The condition behind {@code key} is gone: the user's entry for it is
     * removed — dismissed ones too, so that the same condition coming back
     * raises a fresh notice rather than staying silent.
     *
     * @return true when there was one to remove
     */
    boolean resolve(UserId userId, String key);

    /**
     * The other half of a check that runs again and again: everything it
     * raised under {@code prefix} that it no longer raises is cleared. What is
     * still in {@code keep} stays exactly as it is — read, unread or dismissed
     * — because the condition behind it has not changed.
     *
     * @return how many entries were cleared
     */
    int resolveOthers(UserId userId, String prefix, Collection<String> keep);

    /** Everything still on the user's list, newest first. */
    List<Notification> open(UserId userId);

    /** What the bell counts: entries the user has not seen yet. */
    long unreadCount(UserId userId);

    /** True when something on the list is waiting for the user to act — how the bell decides to insist. */
    boolean hasActionRequired(UserId userId);

    /** Marks everything the user has on their list as seen — what opening the panel means. */
    void markAllRead(UserId userId);

    /** Puts one entry away; false when the id is not this user's. */
    boolean dismiss(UserId userId, NotificationId id);

    /** Puts the whole list away at once. */
    int dismissAll(UserId userId);
}
