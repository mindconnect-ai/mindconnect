package ai.mindconnect.vectorstore.service;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.vectorstore.domain.StoreScope;
import ai.mindconnect.vectorstore.domain.VectorStoreCaller;
import ai.mindconnect.vectorstore.domain.VectorStoreDefinition;
import ai.mindconnect.vectorstore.domain.VectorStoreSpec;

import java.util.Optional;

/**
 * The one rule for a chat's upload store, which the model's tools, the REST API and the admin UI share:
 * which name is a chat's store, who may reach it, and how it is registered and claimed.
 *
 * <p>A knowledge base is open; a chat's upload store answers only to its owner, or, where no owner was
 * recorded (stores registered before owners were), to its own chat. A chat store is one registered with
 * a {@link StoreScope.Session session scope} or one whose name, stripped and in its key form, starts with
 * {@value #CHAT_STORE_PREFIX}; its chat is the scope's session, else the session the name carries. An
 * owner reaches the store after the chat is deleted; {@code " session-x"} and {@code "SESSION-x"} are
 * chat {@code x}'s store, the latter filed under its key.
 */
public final class ChatStorePolicy {

    /** The name prefix of a chat's upload store: {@code session-<sessionId>}. */
    public static final String CHAT_STORE_PREFIX = "session-";

    private ChatStorePolicy() {
    }

    /** The name of {@code chat}'s upload store. */
    public static String chatStoreName(SessionId chat) {
        return CHAT_STORE_PREFIX + chat.value();
    }

    /**
     * Whether {@code caller} may reach the store.
     *
     * @param registered the store's definition; empty when it has none
     */
    public static boolean isReachable(String name, Optional<VectorStoreDefinition> registered,
                                      VectorStoreCaller caller) {
        if (!isChatStore(name, registered)) {
            return true;
        }
        Optional<UserId> owner = registered.flatMap(VectorStoreDefinition::owner);
        if (owner.isPresent()) {
            return caller.user().equals(owner);
        }
        return chatSessionOf(name, registered).filter(session -> actsIn(caller, session)).isPresent();
    }

    /** Whether the store is a chat's upload store. */
    public static boolean isChatStore(String name, Optional<VectorStoreDefinition> registered) {
        return registered.map(d -> d.scope() instanceof StoreScope.Session).orElse(false) || isChatStoreName(name);
    }

    /** Whether {@code name} is reserved for chat upload stores. */
    public static boolean isChatStoreName(String name) {
        return name != null && VectorStoreDefinition.keyOf(name.strip()).startsWith(CHAT_STORE_PREFIX);
    }

    /** The session of the chat a store belongs to; empty for a knowledge base and where none is known. */
    public static Optional<String> chatSessionOf(String name, Optional<VectorStoreDefinition> registered) {
        return registered.flatMap(d -> d.scope().session()).map(SessionId::value).or(() -> nameSession(name));
    }

    /** {@link #chatSessionOf} as a session id; empty where the name carries none that is valid. */
    public static Optional<SessionId> chatOf(String name, Optional<VectorStoreDefinition> registered) {
        return chatSessionOf(name, registered).flatMap(ChatStorePolicy::sessionId);
    }

    /** The session a chat store's name carries; empty for any other name. */
    public static Optional<String> nameSession(String name) {
        if (!isChatStoreName(name)) {
            return Optional.empty();
        }
        String session = VectorStoreDefinition.keyOf(name.strip()).substring(CHAT_STORE_PREFIX.length());
        return session.isEmpty() ? Optional.empty() : Optional.of(session);
    }

    /**
     * The scope a new store {@code name} is registered with: a chat's own upload store — its name carries
     * a chat the caller acts in — is that chat's whatever scope was asked, otherwise its owner would never
     * be recorded; any other store the scope asked.
     */
    public static StoreScope scopeFor(String name, VectorStoreSpec spec) {
        return ownChat(name, spec.caller()).map(StoreScope::session).orElse(spec.scope());
    }

    /** The owner a new store with {@code scope} gets: a session-scoped store is the chat's user's. */
    public static Optional<UserId> ownerFor(StoreScope scope, VectorStoreCaller caller) {
        return scope instanceof StoreScope.Session ? caller.user() : Optional.empty();
    }

    /**
     * {@code existing} claimed for the chat of {@code scope} and {@code owner}, when it lacks an owner: one
     * registered before owners were recorded, or one registered under the chat's {@code session-} name
     * with another scope (a tool wrote into it before any upload). A store that has an owner, or that
     * belongs to another chat, stays as it is: empty.
     */
    public static Optional<VectorStoreDefinition> claim(VectorStoreDefinition existing, StoreScope scope,
                                                        Optional<UserId> owner) {
        if (owner.isEmpty() || existing.owner().isPresent() || !(scope instanceof StoreScope.Session session)) {
            return Optional.empty();
        }
        boolean itsChat = existing.scope() instanceof StoreScope.Session own
                ? own.id().equals(session.id())
                : existing.key().equals(VectorStoreDefinition.keyOf(chatStoreName(session.id())));
        return itsChat ? Optional.of(existing.withScope(scope).withOwner(owner.get())) : Optional.empty();
    }

    /**
     * The store as the installation's access policy knows it: by its name, with the scope it is registered
     * with and the user it belongs to, if any; a chat's store by its name alone is {@code SESSION}.
     *
     * @param registered the store's definition; empty when it has none
     */
    public static AccessResource.VectorStore resource(String name, Optional<VectorStoreDefinition> registered) {
        AccessResource.VectorStore store = AccessResource.VectorStore.of(name);
        if (registered.isEmpty()) {
            return isChatStoreName(name) ? store.withScope(AccessResource.VectorStore.Scope.SESSION) : store;
        }
        AccessResource.VectorStore scoped = store.withScope(switch (registered.get().scope()) {
            case StoreScope.Global ignored -> AccessResource.VectorStore.Scope.GLOBAL;
            case StoreScope.Agent ignored -> AccessResource.VectorStore.Scope.AGENT;
            case StoreScope.Session ignored -> AccessResource.VectorStore.Scope.SESSION;
        });
        return registered.get().owner().map(scoped::withOwner).orElse(scoped);
    }

    /** The chat whose own upload store {@code name} is, when the caller acts in it. */
    private static Optional<SessionId> ownChat(String name, VectorStoreCaller caller) {
        return nameSession(name).filter(session -> actsIn(caller, session)).flatMap(ChatStorePolicy::sessionId);
    }

    private static boolean actsIn(VectorStoreCaller caller, String session) {
        return caller.chats().stream().anyMatch(chat -> chat.value().equals(session));
    }

    private static Optional<SessionId> sessionId(String value) {
        try {
            return Optional.of(SessionId.of(value));
        } catch (IllegalArgumentException notAnId) {
            return Optional.empty();
        }
    }
}
