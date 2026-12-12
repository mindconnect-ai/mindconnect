package ai.mindconnect.agent.api.service.connection;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.user.domain.Notification;

import java.util.List;

/**
 * One thing that can still be missing for a user, looked at when they sign in.
 *
 * An error in the middle of a chat is a bad place to find out that a tool
 * wants a mailbox configured; a check turns that into a notice waiting for them.
 *
 * <p>Implement it as a Spring bean. A check is
 * <b>idempotent by construction</b>: it says what is missing <em>now</em>, and
 * the service behind it collapses a repeated answer onto the entry the user
 * already has. Whatever it stops raising is cleared — so a check must return
 * its whole current answer every time, not the difference since last time.
 *
 * <p>Keep it cheap. It runs on a request thread, once per sign-in, in front of
 * a page the user is waiting for.
 */
public interface SetupCheck {

    String keyPrefix();

    List<Notification.Draft> run(UserId user);
}
