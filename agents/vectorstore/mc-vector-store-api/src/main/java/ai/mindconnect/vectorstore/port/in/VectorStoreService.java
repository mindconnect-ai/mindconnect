package ai.mindconnect.vectorstore.port.in;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.vectorstore.domain.EntityRef;
import ai.mindconnect.vectorstore.domain.IndexDefinition;
import ai.mindconnect.vectorstore.domain.IndexView;
import ai.mindconnect.vectorstore.domain.VectorStoreCaller;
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
 */
public interface VectorStoreService {

    /** The store by its definition as it is — registered or the default template's — registering nothing. */
    VectorStore get(String name);

    /**
     * The store, registered on the fly from {@code spec} when it does not exist yet; an existing store
     * keeps its own settings. A chat's own upload store is registered as that chat's, owned by the
     * caller's user, and claimed for it when it has no owner yet.
     *
     * @throws IllegalArgumentException for an unknown template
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

    /** Whether {@code caller} may reach the store: a knowledge base is open, a chat's upload store is not. */
    boolean isReachable(String name, VectorStoreCaller caller);

    /**
     * The store as the installation's access policy knows it: by its name, with the scope it is
     * registered with and the user it belongs to, if any.
     */
    AccessResource.VectorStore resourceOf(String name);

    List<VectorStoreDefinition> findDefinitions();

    Optional<VectorStoreDefinition> findDefinition(String name);

    /** Overwrites a store's definition — a store may diverge from its template. */
    void saveDefinition(VectorStoreDefinition definition);

    /** Takes every member off the store, then removes its definition; files stay for other stores. */
    void deleteDefinition(String name);

    /** The names of the stores that list {@code member}. */
    List<String> findStoresListing(EntityRef member);

    /** The built-in default plus every template persisted in the namespace. */
    List<VectorStoreTemplate> findTemplates();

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
    List<IndexView> findIndexes();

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
