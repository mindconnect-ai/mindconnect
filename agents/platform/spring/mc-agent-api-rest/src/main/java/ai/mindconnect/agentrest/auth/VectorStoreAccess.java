package ai.mindconnect.agentrest.auth;

import ai.mindconnect.vectorstore.tools.ChatStorePolicy;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.vectorstore.tools.VectorStoreInstance;
import org.springframework.stereotype.Component;

/**
 * Who may reach a vector store, for a user calling the REST API or the admin UI:
 * {@link ChatStorePolicy}, with the user acting inside a chat when the chat's session
 * is theirs. Namespace admins get no further than anyone else.
 *
 * <p>A chat store's name counts for a store that is not registered yet, or somebody
 * could create {@code session-<someone else's session>} and read what lands there
 * later — which is also why nobody may create a store under such a name by hand.
 */
@Component
public class VectorStoreAccess {

    /** The name prefix of a chat's upload store: {@code session-<sessionId>}. */
    public static final String CHAT_STORE_PREFIX = ChatStorePolicy.CHAT_STORE_PREFIX;

    /** Why a store cannot be created under a chat upload store's name. */
    public static final String RESERVED_NAME =
            "Store names starting with '" + CHAT_STORE_PREFIX + "' belong to chat upload stores — choose another name.";

    private final SessionAccess sessionAccess;

    public VectorStoreAccess(SessionAccess sessionAccess) {
        this.sessionAccess = sessionAccess;
    }

    /** Whether {@code caller} may reach the registered store {@code instance}. */
    public boolean reachable(VectorStoreInstance instance, UserId caller) {
        return reachable(instance.name(), instance, caller);
    }

    /**
     * Whether {@code caller} may reach the store {@code name}.
     *
     * @param registered the store's registration; null when it has none
     */
    public boolean reachable(String name, VectorStoreInstance registered, UserId caller) {
        return ChatStorePolicy.reachable(name, registered, caller, session -> ownsSession(session, caller));
    }

    /** Whether {@code name} is reserved for chat upload stores. */
    public static boolean isChatStoreName(String name) {
        return ChatStorePolicy.isChatStoreName(name);
    }

    private boolean ownsSession(String sessionId, UserId caller) {
        try {
            return sessionAccess.owned(SessionId.of(sessionId), caller).isPresent();
        } catch (IllegalArgumentException notASessionId) {
            return false;
        }
    }
}
