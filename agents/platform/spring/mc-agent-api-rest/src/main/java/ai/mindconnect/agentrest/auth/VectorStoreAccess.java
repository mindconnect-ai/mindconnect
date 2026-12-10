package ai.mindconnect.agentrest.auth;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.vectorstore.tools.ChatStorePolicy;
import ai.mindconnect.vectorstore.tools.VectorStoreInstance;
import org.springframework.stereotype.Component;

/**
 * Who may reach a vector store, for a user calling the REST API or the admin UI:
 * {@link ChatStorePolicy}, with the user acting inside a chat when the chat's session
 * is theirs. Namespace admins get no further than anyone else. What a caller may do with
 * a knowledge base is the installation's access policy's ({@link #allows}).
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
    private final Oversight oversight;

    public VectorStoreAccess(SessionAccess sessionAccess, Oversight oversight) {
        this.sessionAccess = sessionAccess;
        this.oversight = oversight;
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

    /**
     * Whether {@code caller} may {@code action} the store {@code name}: reach it, and — for a knowledge
     * base — what the installation's access policy says: {@link AccessAction#USE} to search,
     * {@link AccessAction#WRITE} to add or remove entries, {@link AccessAction#MANAGE} to create or delete
     * it. A chat's upload store is its user's whole, as {@link #reachable} answers.
     *
     * @param registered the store's registration; null when it has none
     */
    public boolean allows(String name, VectorStoreInstance registered, UserId caller, AccessAction action) {
        return reachable(name, registered, caller) && (ChatStorePolicy.isChatStore(name, registered)
                || oversight.allows(caller, action, ChatStorePolicy.resource(name, registered)));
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
