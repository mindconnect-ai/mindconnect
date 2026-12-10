package ai.mindconnect.vectorstore.domain;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;

import java.util.Collection;
import java.util.Optional;
import java.util.Set;

/**
 * Who works with a store: the user, and the chats the call acts in — its session and the top of its
 * sub-agent chain. A chat's upload store answers only to its owner or, where none was recorded, to
 * its own chat.
 *
 * @param user  the caller's user; empty when there is none to speak of
 * @param chats the sessions the call acts in; empty outside any chat
 */
public record VectorStoreCaller(Optional<UserId> user, Set<SessionId> chats) {

    public VectorStoreCaller {
        user = user == null ? Optional.empty() : user;
        chats = chats == null ? Set.of() : Set.copyOf(chats);
    }

    /** No user and no chat: an admin or a program acting on the namespace as a whole. */
    public static VectorStoreCaller none() {
        return new VectorStoreCaller(Optional.empty(), Set.of());
    }

    public static VectorStoreCaller of(Optional<UserId> user, Collection<SessionId> chats) {
        return new VectorStoreCaller(user, Set.copyOf(chats));
    }

    /** Whether the call acts in the chat with this session id. */
    public boolean actsIn(SessionId chat) {
        return chats.contains(chat);
    }
}
