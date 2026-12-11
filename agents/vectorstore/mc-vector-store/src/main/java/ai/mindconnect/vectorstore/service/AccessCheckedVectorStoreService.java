package ai.mindconnect.vectorstore.service;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessDeniedException;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.port.in.AccessGrantFollower;
import ai.mindconnect.agent.access.port.in.AccessGuard;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.vectorstore.domain.EntityRef;
import ai.mindconnect.vectorstore.domain.IndexDefinition;
import ai.mindconnect.vectorstore.domain.IndexView;
import ai.mindconnect.vectorstore.domain.StoreScope;
import ai.mindconnect.vectorstore.domain.VectorStoreDefinition;
import ai.mindconnect.vectorstore.domain.VectorStoreSpec;
import ai.mindconnect.vectorstore.domain.VectorStoreTemplate;
import ai.mindconnect.vectorstore.port.in.VectorStore;
import ai.mindconnect.vectorstore.port.in.VectorStoreService;

import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * The vector stores as whoever the current work runs for may use them — the user of the thread's scope, or the
 * system where the scope has none — every call asking the installation's {@link AccessGuard} about the store
 * first: one it may not {@link AccessAction#READ read} does not exist to it ({@link NoSuchElementException});
 * searching needs {@link AccessAction#USE}, changing the entries {@link AccessAction#WRITE}, registering,
 * changing and deleting a store {@link AccessAction#MANAGE}, refused with {@link AccessDeniedException}. A
 * chat's upload store without a recorded owner belongs to the user of its chat. The namespace's templates and
 * indexes are read by every user of the namespace; saving and deleting one needs {@link AccessAction#MANAGE} on
 * the namespace ({@link AccessResource.Namespace}), and so does purging a namespace, on the purged one. A store
 * deleted is told to
 * the {@link AccessGrantFollower} as the guard was asked about it — a chat's store with its owner — so that the
 * grants on its name go with it. It is the only vector store service the registry
 * hands out; the guard is asked at each call, and where none is installed nothing is checked.
 */
public final class AccessCheckedVectorStoreService implements VectorStoreService {

    private final VectorStoreService service;
    private final Supplier<Optional<AccessGuard>> guard;
    private final Supplier<Optional<AccessGrantFollower>> follower;
    private final Function<SessionId, Optional<UserId>> chatUser;
    private final Supplier<Namespace> namespace;

    /**
     * @param follower  what keeps the grants with the stores' names, if anything does
     * @param chatUser  the user a chat belongs to; empty where the chat is not known
     * @param namespace the namespace the current work runs in, whose templates and indexes these are
     */
    public AccessCheckedVectorStoreService(VectorStoreService service, Supplier<Optional<AccessGuard>> guard,
                                           Supplier<Optional<AccessGrantFollower>> follower,
                                           Function<SessionId, Optional<UserId>> chatUser,
                                           Supplier<Namespace> namespace) {
        this.service = service;
        this.guard = guard;
        this.follower = follower;
        this.chatUser = chatUser;
        this.namespace = namespace;
    }

    @Override
    public VectorStore get(String name) {
        AccessResource.VectorStore store = readable(name);
        return new AccessCheckedVectorStore(service.get(name), store, guard);
    }

    @Override
    public VectorStore getOrCreate(String name, VectorStoreSpec spec) {
        StoreScope scope = ChatStorePolicy.scopeFor(name, spec);
        return checkedCreate(name, ChatStorePolicy.resource(name, scope, ChatStorePolicy.ownerFor(scope, spec.caller())),
                () -> service.getOrCreate(name, spec));
    }

    @Override
    public VectorStore getOrCreateChatStore(SessionId chat, Optional<UserId> user) {
        String name = chatStoreName(chat);
        return checkedCreate(name, ChatStorePolicy.resource(name, StoreScope.session(chat), user),
                () -> service.getOrCreateChatStore(chat, user));
    }

    @Override
    public String chatStoreName(SessionId chat) {
        return service.chatStoreName(chat);
    }

    @Override
    public Optional<SessionId> chatOf(String name) {
        return reads(name) ? service.chatOf(name) : Optional.empty();
    }

    @Override
    public List<VectorStoreDefinition> findDefinitions() {
        return service.findDefinitions().stream().filter(definition -> reads(resource(definition.name(),
                Optional.of(definition)))).toList();
    }

    @Override
    public Optional<VectorStoreDefinition> findDefinition(String name) {
        return service.findDefinition(name).filter(definition -> reads(resource(name, Optional.of(definition))));
    }

    @Override
    public void saveDefinition(VectorStoreDefinition definition) {
        require(AccessAction.MANAGE, readable(definition.name()));
        service.saveDefinition(definition);
    }

    @Override
    public void deleteDefinition(String name) {
        AccessResource.VectorStore store = readable(name);
        require(AccessAction.MANAGE, store);
        service.deleteDefinition(name);
        follower.get().ifPresent(found -> found.deleted(store));
    }

    @Override
    public List<String> findStoresListing(EntityRef member) {
        return service.findStoresListing(member).stream().filter(this::reads).toList();
    }

    @Override
    public List<VectorStoreTemplate> findTemplates() {
        return service.findTemplates();
    }

    @Override
    public Optional<VectorStoreTemplate> findTemplate(String name) {
        return service.findTemplate(name);
    }

    @Override
    public VectorStoreTemplate saveTemplate(VectorStoreTemplate template) {
        requireManagesNamespace();
        return service.saveTemplate(template);
    }

    @Override
    public void deleteTemplate(String name) {
        requireManagesNamespace();
        service.deleteTemplate(name);
    }

    @Override
    public List<IndexView> findIndexes() {
        return service.findIndexes();
    }

    @Override
    public Optional<IndexView> findIndex(String name) {
        return service.findIndex(name);
    }

    @Override
    public IndexView saveIndex(IndexDefinition index) {
        requireManagesNamespace();
        return service.saveIndex(index);
    }

    @Override
    public boolean deleteIndex(String name) {
        requireManagesNamespace();
        return service.deleteIndex(name);
    }

    @Override
    public Optional<String> systemDatabase() {
        return service.systemDatabase();
    }

    @Override
    public void purge(Namespace namespace) {
        requireManages(namespace);
        service.purge(namespace);
    }

    /**
     * A store the caller may read — registered, or by its name alone, as another chat's store is not — to be
     * written into where it exists, else to be registered as {@code registered} says: a chat's own store is its
     * user's, any other the managers' to register.
     */
    private VectorStore checkedCreate(String name, AccessResource.VectorStore registered, Supplier<VectorStore> body) {
        Optional<VectorStoreDefinition> existing = service.findDefinition(name);
        AccessResource.VectorStore store = resource(name, existing);
        if (!reads(store)) {
            throw notFound(name);
        }
        if (existing.isPresent()) {
            require(AccessAction.WRITE, store);
        } else {
            store = registered;
            require(AccessAction.MANAGE, store);
        }
        return new AccessCheckedVectorStore(body.get(), store, guard);
    }

    /** The store as the guard knows it, when the caller may read it. */
    private AccessResource.VectorStore readable(String name) {
        AccessResource.VectorStore store = resource(name, service.findDefinition(name));
        if (!reads(store)) {
            throw notFound(name);
        }
        return store;
    }

    private boolean reads(String name) {
        return reads(resource(name, service.findDefinition(name)));
    }

    private boolean reads(AccessResource.VectorStore store) {
        return guard.get().map(found -> found.allows(AccessAction.READ, store)).orElse(true);
    }

    private void require(AccessAction action, AccessResource.VectorStore store) {
        guard.get().ifPresent(found -> found.require(action, store));
    }

    /** Templates and indexes are the namespace's configuration: its managers shape them. */
    private void requireManagesNamespace() {
        requireManages(namespace.get());
    }

    private void requireManages(Namespace namespace) {
        guard.get().ifPresent(found -> found.require(AccessAction.MANAGE,
                AccessResource.Namespace.of(namespace.value())));
    }

    /** A chat's store that names no owner is its chat's user's, where the chat is known. */
    private AccessResource.VectorStore resource(String name, Optional<VectorStoreDefinition> registered) {
        AccessResource.VectorStore store = ChatStorePolicy.resource(name, registered);
        if (store.owner() != null || store.scope() != AccessResource.VectorStore.Scope.SESSION) {
            return store;
        }
        return ChatStorePolicy.chatOf(name, registered).flatMap(chatUser).map(store::withOwner).orElse(store);
    }

    private static NoSuchElementException notFound(String name) {
        return new NoSuchElementException("There is no vector store '" + name + "'");
    }
}
