package ai.mindconnect.vectorstore.tools;

import java.util.Optional;
import java.util.function.Predicate;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessResource;

/**
 * Who may reach a vector store: the one rule the model's tools and the REST API and admin UI share.
 * A knowledge base is open; a chat's upload store answers only to its owner, or, where no owner was
 * recorded (stores registered before owners were), to its own chat.
 *
 * <p>A chat store is one registered with scope {@code SESSION} or one whose name, stripped and in the
 * registry's key form, starts with {@value #CHAT_STORE_PREFIX}; its chat is the registration's
 * {@code scopeRef}, else the session the name carries. Decisions where the two sides once differed:
 * an owner reaches the store after the chat is deleted; a store without owner answers to its chat only;
 * {@code SESSION} with no {@code scopeRef} answers to its owner (or the chat its name carries) only;
 * {@code " session-x"} and {@code "SESSION-x"} are chat {@code x}'s store, the latter filed under its key.
 */
public final class ChatStorePolicy {

    /** The name prefix of a chat's upload store: {@code session-<sessionId>}. */
    public static final String CHAT_STORE_PREFIX = "session-";

    private ChatStorePolicy() {
    }

    /**
     * Whether a caller may reach the store.
     *
     * @param registered the store's registration; null when it has none
     * @param user       the caller's user; null when there is none to speak of
     * @param inChat     whether the caller acts inside the chat with this session id
     */
    public static boolean reachable(String name, VectorStoreInstance registered, UserId user, Predicate<String> inChat) {
        if (!isChatStore(name, registered)) {
            return true;
        }
        if (registered != null && registered.owner() != null) {
            return user != null && registered.owner().equals(user.value());
        }
        return chatSessionOf(name, registered).filter(inChat).isPresent();
    }

    /** Whether the store is a chat's upload store. */
    public static boolean isChatStore(String name, VectorStoreInstance registered) {
        return (registered != null && registered.scope() == VectorStoreInstance.Scope.SESSION)
                || isChatStoreName(name);
    }

    /** Whether {@code name} is reserved for chat upload stores. */
    public static boolean isChatStoreName(String name) {
        return name != null && VectorStoreRegistry.key(name.strip()).startsWith(CHAT_STORE_PREFIX);
    }

    /** The session of the chat a store belongs to; empty for a knowledge base and where none is known. */
    public static Optional<String> chatSessionOf(String name, VectorStoreInstance registered) {
        if (registered != null && registered.scope() == VectorStoreInstance.Scope.SESSION
                && registered.scopeRef() != null && !registered.scopeRef().isBlank()) {
            return Optional.of(registered.scopeRef());
        }
        return nameSession(name);
    }

    /**
     * The store as the installation's access policy knows it: by its name, with the scope it is registered
     * with and the user it belongs to, if any; a chat's store by its name alone is {@code SESSION}.
     *
     * @param registered the store's registration; null when it has none
     */
    public static AccessResource.VectorStore resource(String name, VectorStoreInstance registered) {
        AccessResource.VectorStore store = AccessResource.VectorStore.of(name);
        if (registered == null) {
            return isChatStoreName(name) ? store.withScope(AccessResource.VectorStore.Scope.SESSION) : store;
        }
        AccessResource.VectorStore scoped = store.withScope(switch (registered.scope()) {
            case GLOBAL -> AccessResource.VectorStore.Scope.GLOBAL;
            case AGENT -> AccessResource.VectorStore.Scope.AGENT;
            case SESSION -> AccessResource.VectorStore.Scope.SESSION;
        });
        return registered.owner() == null ? scoped : scoped.withOwner(UserId.of(registered.owner()));
    }

    /** The session a chat store's name carries; empty for any other name. */
    public static Optional<String> nameSession(String name) {
        if (!isChatStoreName(name)) {
            return Optional.empty();
        }
        String session = VectorStoreRegistry.key(name.strip()).substring(CHAT_STORE_PREFIX.length());
        return session.isEmpty() ? Optional.empty() : Optional.of(session);
    }
}
