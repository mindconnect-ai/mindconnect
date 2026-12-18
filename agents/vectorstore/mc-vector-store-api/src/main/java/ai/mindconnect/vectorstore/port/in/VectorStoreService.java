package ai.mindconnect.vectorstore.port.in;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.vectorstore.domain.EntityRef;
import ai.mindconnect.vectorstore.domain.IndexDefinition;
import ai.mindconnect.vectorstore.domain.IndexView;
import ai.mindconnect.vectorstore.domain.VectorStoreDefinition;
import ai.mindconnect.vectorstore.domain.VectorStoreSpec;
import ai.mindconnect.vectorstore.domain.VectorStoreTemplate;

import java.util.List;
import java.util.Optional;

/**
 * The vector stores of the namespace the current call works in: templates, store definitions, the
 * indexes their chunks live in, and the stores themselves as {@link VectorStore} handles.
 *
 * <p>The host's {@code vector-store.*} settings form the built-in {@value VectorStoreTemplate#DEFAULT}
 * template (not persisted, always present); a store name nobody registered resolves to it.
 *
 * <p>The service the registry hands out asks the installation's access guard for whoever the current work
 * runs for, store by store ({@link ai.mindconnect.agent.access.domain.AccessResource.VectorStore}): a store
 * the caller may not {@code READ} does not exist to it — it is missing from the lists, and naming it throws
 * {@link ai.mindconnect.common.NotFoundException}; searching needs {@code USE}, changing the entries {@code WRITE}, registering,
 * changing and deleting a store {@code MANAGE}, refused with
 * {@link ai.mindconnect.agent.access.domain.AccessDeniedException}. A chat's upload store belongs to the
 * chat's user. Templates and indexes are not checked here. Work that must reach every store runs as the
 * system.
 */
public interface VectorStoreService {

    /**
     * The store by its definition as it is, registering nothing. A name nobody registered is a store of the
     * default template that holds nothing yet — on purpose: a chat's own store is searched before its first
     * upload, and reading never creates a store. So an unknown name is no error here; a host that must tell a
     * typo from an empty store asks {@link #findDefinition} first, and {@link #getOrCreate} registers one.
     *
     * @throws ai.mindconnect.common.NotFoundException for a store the caller may not read
     */
    VectorStore get(String name);

    /**
     * The store, registered on the fly from {@code spec} when it does not exist yet; an existing store
     * keeps its own settings. A chat's own upload store is registered as that chat's, owned by the
     * caller's user, and claimed for it when it has no owner yet.
     *
     * @throws IllegalArgumentException for an unknown template, and for a chat store's name registered for
     *                                  anything but its own chat
     */
    VectorStore getOrCreate(String name, VectorStoreSpec spec);

    /** The upload store of {@code chat}, owned by {@code user}, from the chat-uploads template. */
    VectorStore getOrCreateChatStore(SessionId chat, Optional<UserId> user);

    /** The name of {@code chat}'s upload store. */
    String chatStoreName(SessionId chat);

    /**
     * The chat whose upload store {@code name} is: the session it is registered for, else the one its name
     * carries; empty for a knowledge base.
     */
    Optional<SessionId> chatOf(String name);

    List<VectorStoreDefinition> getDefinitions();

    Optional<VectorStoreDefinition> findDefinition(String name);

    /** Overwrites a store's definition — a store may diverge from its template. */
    void saveDefinition(VectorStoreDefinition definition);

    /** Takes every member off the store, then removes its definition; files stay for other stores. */
    void deleteDefinition(String name);

    /** The names of the stores that list {@code member}. */
    List<String> getStoresListing(EntityRef member);

    /** The built-in default plus every template persisted in the namespace. */
    List<VectorStoreTemplate> getTemplates();

    Optional<VectorStoreTemplate> findTemplate(String name);

    /**
     * Saves the template against the version it carries, stored one higher.
     *
     * @return the template as stored, with its new version
     * @throws ai.mindconnect.common.StaleVersionException when it was saved by someone else meanwhile
     */
    VectorStoreTemplate saveTemplate(VectorStoreTemplate template);

    void deleteTemplate(String name);

    /** The indexes the namespace can use: the built-in ones, as the namespace may have redefined them, then its own. */
    List<IndexView> getIndexes();

    Optional<IndexView> findIndex(String name);

    /** Saves an index definition of the namespace — a built-in name moves that index. Passwords are stored encrypted. */
    IndexView saveIndex(IndexDefinition index);

    /**
     * Deletes the namespace's definition; a built-in name then falls back to the host's.
     *
     * @return whether there was one to delete
     */
    boolean deleteIndex(String name);

    /**
     * The database a pgvector index without a JDBC URL uses, for people; empty when there is none and
     * such an index would fall back to files.
     */
    Optional<String> systemDatabase();

    /**
     * Removes what {@code namespace} kept in indexes of a database of their own — the namespace purge
     * clears the application's database by itself — and forgets what was opened for it.
     */
    void purge(Namespace namespace);
}
