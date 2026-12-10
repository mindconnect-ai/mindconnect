package ai.mindconnect.agentrest.auth;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.vectorstore.domain.VectorStoreCaller;
import ai.mindconnect.vectorstore.port.in.VectorStoreService;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Optional;

/**
 * Who may reach a vector store, for a user calling the REST API or the admin UI: the vector stores'
 * own rule ({@link VectorStoreService#isReachable}), with the user acting inside a chat when the chat's
 * session is theirs. Namespace admins get no further than anyone else. What a caller may do with a
 * knowledge base is the installation's access policy's ({@link #allows}).
 *
 * <p>A chat store's name counts for a store that is not registered yet, or somebody could create
 * {@code session-<someone else's session>} and read what lands there later — which is also why nobody
 * may create a store under such a name by hand.
 *
 * <p>A runtime without vector stores has no store to reach and no name to reserve.
 */
@Component
public class VectorStoreAccess {

    /** Why a store cannot be created under a chat upload store's name. */
    public static final String RESERVED_NAME =
            "Store names starting with 'session-' belong to chat upload stores — choose another name.";

    private final SessionAccess sessionAccess;
    private final ObjectProvider<VectorStoreService> vectorStoreService;
    private final Oversight oversight;

    public VectorStoreAccess(SessionAccess sessionAccess, ObjectProvider<VectorStoreService> vectorStoreService,
                             Oversight oversight) {
        this.sessionAccess = sessionAccess;
        this.vectorStoreService = vectorStoreService;
        this.oversight = oversight;
    }

    /** Whether {@code caller} may reach the store {@code name}, registered or not. */
    public boolean isReachable(String name, UserId caller) {
        return Optional.ofNullable(vectorStoreService.getIfAvailable()).map(service -> {
            List<SessionId> ownChat = service.chatOf(name)
                    .filter(chat -> sessionAccess.owned(chat, caller).isPresent())
                    .stream().toList();
            return service.isReachable(name, VectorStoreCaller.of(Optional.of(caller), ownChat));
        }).orElse(false);
    }

    /**
     * Whether {@code caller} may {@code action} the store {@code name}: reach it, and — for a knowledge
     * base — what the installation's access policy says: {@link AccessAction#USE} to search,
     * {@link AccessAction#WRITE} to add or remove entries, {@link AccessAction#MANAGE} to create or delete
     * it. A chat's upload store is its user's whole, as {@link #isReachable} answers.
     */
    public boolean allows(String name, UserId caller, AccessAction action) {
        return isReachable(name, caller) && (isReserved(name)
                || oversight.allows(caller, action, vectorStoreService.getObject().resourceOf(name)));
    }

    /** Whether nobody may create a store {@code name} by hand: it is, or would be, a chat's upload store. */
    public boolean isReserved(String name) {
        return Optional.ofNullable(vectorStoreService.getIfAvailable())
                .map(service -> !service.isReachable(name, VectorStoreCaller.none()))
                .orElse(false);
    }
}
