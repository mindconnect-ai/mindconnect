package ai.mindconnect.vectorstore.domain;

import ai.mindconnect.agent.UserId;

import java.time.Instant;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * One concrete vector store: a named list of members — files, documents, mail — whose embedded
 * chunks a search looks through. Created from a {@link VectorStoreTemplate}; the template's settings
 * are <em>copied</em> here at creation, so the store owns its configuration and may diverge from the
 * template later. {@code templateName} is provenance, not a live link.
 *
 * <p>The chunks are not the store's: they live once per entity in the namespace's embedding index,
 * and a file listed by three stores is embedded once. The store only keeps which members it lists.
 *
 * @param index the {@link IndexDefinition} its chunks are kept in, copied from the template; empty
 *              follows {@link VectorStoreTemplate#indexByName the template's rule} by the template's name
 * @param owner the user a store's content belongs to — for a chat's upload store, the user of that
 *              chat; empty for shared stores and where no owner was recorded
 */
public record VectorStoreDefinition(
        String name,
        Optional<String> templateName,
        String embeddingConfig,
        Optional<String> ingestionWorkflow,
        Map<String, String> metadata,
        StoreScope scope,
        Optional<UserId> owner,
        Instant createdAt,
        Optional<String> index
) {

    public VectorStoreDefinition {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("A vector store needs a name");
        }
        templateName = templateName == null ? Optional.empty() : templateName;
        ingestionWorkflow = ingestionWorkflow == null ? Optional.empty() : ingestionWorkflow.filter(w -> !w.isBlank());
        metadata = metadata == null ? Map.of() : Map.copyOf(metadata);
        scope = scope == null ? StoreScope.GLOBAL : scope;
        owner = owner == null ? Optional.empty() : owner;
        index = index == null ? Optional.empty() : index.filter(i -> !i.isBlank());
    }

    /** Creation: the template's settings copied onto a new store. */
    public static VectorStoreDefinition fromTemplate(String name, VectorStoreTemplate template, StoreScope scope,
                                                     Optional<UserId> owner) {
        return new VectorStoreDefinition(name, Optional.of(template.name()), template.embeddingConfig(),
                template.ingestionWorkflow(), template.metadata(), scope, owner, Instant.now(),
                Optional.of(template.effectiveIndex()));
    }

    public VectorStoreDefinition withScope(StoreScope scope) {
        return new VectorStoreDefinition(name, templateName, embeddingConfig, ingestionWorkflow, metadata, scope,
                owner, createdAt, index);
    }

    public VectorStoreDefinition withOwner(UserId owner) {
        return new VectorStoreDefinition(name, templateName, embeddingConfig, ingestionWorkflow, metadata, scope,
                Optional.of(owner), createdAt, index);
    }

    public VectorStoreDefinition withEmbeddingConfig(String embeddingConfig) {
        return new VectorStoreDefinition(name, templateName, embeddingConfig, ingestionWorkflow, metadata, scope,
                owner, createdAt, index);
    }

    public VectorStoreDefinition withIndex(String index) {
        return new VectorStoreDefinition(name, templateName, embeddingConfig, ingestionWorkflow, metadata, scope,
                owner, createdAt, Optional.ofNullable(index));
    }

    /** The index its chunks are kept in: its own, else the template's rule by the template's name. */
    public String effectiveIndex() {
        return index.orElseGet(() -> VectorStoreTemplate.indexByName(templateName.orElse("")));
    }

    /** The key this store is filed under: {@link #keyOf} its name. */
    public String key() {
        return keyOf(name);
    }

    /**
     * What a name is stored under: lower case, every character but {@code [a-z0-9._-]} a dash — the file
     * name on files, the id in the database. {@code Chat Uploads} and {@code chat-uploads} are one record.
     */
    public static String keyOf(String name) {
        return name.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9._-]", "-");
    }
}
