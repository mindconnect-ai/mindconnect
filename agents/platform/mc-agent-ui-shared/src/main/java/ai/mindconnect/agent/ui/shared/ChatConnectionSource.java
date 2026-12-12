package ai.mindconnect.agent.ui.shared;

import ai.mindconnect.agent.UserId;

import java.util.List;
import java.util.Set;

/**
 * The accounts a user attached for the tools, as the chat shows them: in the
 * tool picker's group headings and in the badge over the composer.
 *
 * <p>Contributed by the host, like {@link ChatHost}: the store, the tests
 * and the profile page that connects an account are the host's. Without a host
 * bean, {@link #NONE} applies and the chat shows nothing about connections.
 */
public interface ChatConnectionSource {

    ChatConnectionSource NONE = new ChatConnectionSource() {};

    /** What is known about one account. */
    enum State { CONNECTED, EXPIRED, ERROR }

    /**
     * One account the user attached.
     *
     * @param detail why it is not usable, as its status says; null while connected
     */
    record Account(String provider, String label, State state, String detail) {

        public boolean usable() {
            return state == State.CONNECTED;
        }
    }

    /** What {@code user} attached for any of {@code providers}, as last known. */
    default List<Account> of(UserId user, Set<String> providers) {
        return List.of();
    }

    /**
     * The same, each account tried out first unless it was tried a moment ago.
     * A test that takes too long keeps what was known: a slow server is not a
     * refused sign-in.
     */
    default List<Account> checked(UserId user, Set<String> providers) {
        return of(user, providers);
    }

    /** Where a user connects an account or connects one again; null when this host keeps none. */
    default String connectHref() {
        return null;
    }
}
