package ai.mindconnect.agent.ui.shared;

import ai.mindconnect.agent.UserId;

import java.util.List;
import java.util.Set;

/**
 * Chat UI and tool picker: the host's view of the accounts a user attached for the tools; without
 * a host bean NONE applies and the chat says nothing about connections.
 */
public interface ChatConnectionSource {

    ChatConnectionSource NONE = new ChatConnectionSource() {};

    enum State { CONNECTED, EXPIRED, ERROR }

    record Account(String provider, String label, State state, String whyNotUsable) {

        public boolean usable() {
            return state == State.CONNECTED;
        }
    }

    default List<Account> of(UserId user, Set<String> providers) {
        return List.of();
    }

    default List<Account> checked(UserId user, Set<String> providers) {
        return of(user, providers);
    }

    default String connectHref() {
        return null;
    }
}
