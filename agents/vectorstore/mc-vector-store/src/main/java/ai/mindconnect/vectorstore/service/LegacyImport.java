package ai.mindconnect.vectorstore.service;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.vectorstore.domain.EmbeddingChunk;
import ai.mindconnect.vectorstore.domain.EntityRef;
import ai.mindconnect.vectorstore.domain.EntityType;
import ai.mindconnect.vectorstore.domain.StoreScope;
import ai.mindconnect.vectorstore.domain.VectorStoreDefinition;
import ai.mindconnect.vectorstore.port.out.EmbeddingIndex;
import ai.mindconnect.vectorstore.port.out.VectorStoreDefinitionRepository;
import ai.mindconnect.vectorstore.service.LegacyStoreSource.LegacyChunk;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Imports old per-store storage ({@link LegacyStoreSource}) into the embedding index as
 * {@link EntityType#DOCUMENT}s of the store.
 *
 * <p>A store lists its documents only once all of them are in the index, and a store that lists something
 * is not looked at again, so an import that breaks off is redone whole on the next start. The old files and
 * tables are left as they were.
 */
public final class LegacyImport {

    private static final Logger log = LoggerFactory.getLogger(LegacyImport.class);

    private final List<LegacyStoreSource> sources;
    private final RepositorySet repositories;
    private final TemplateCatalog templateCatalog;

    public LegacyImport(List<LegacyStoreSource> sources, RepositorySet repositories, TemplateCatalog templateCatalog) {
        this.sources = List.copyOf(sources);
        this.repositories = repositories;
        this.templateCatalog = templateCatalog;
    }

    /**
     * Imports every old store of the namespace that does not list anything yet.
     *
     * @param index          the index a store's chunks go to — the one its template names
     * @param embeddingModel the index key of a store's model — the store was filled with it
     */
    public void importInto(Namespace namespace, Function<VectorStoreDefinition, EmbeddingIndex> index,
                           Function<VectorStoreDefinition, String> embeddingModel) {
        Map<String, Supplier<List<LegacyChunk>>> stores = new LinkedHashMap<>();
        sources.forEach(source -> source.stores(namespace).forEach(stores::putIfAbsent));
        for (Map.Entry<String, Supplier<List<LegacyChunk>>> store : stores.entrySet()) {
            VectorStoreDefinition definition = definitionFor(store.getKey());
            if (!repositories.memberRepository().findAll(definition.name()).isEmpty()) {
                continue;
            }
            try {
                int documents = importStore(definition, store.getValue().get(), index.apply(definition),
                        embeddingModel.apply(definition));
                if (documents > 0) {
                    log.info("Imported vector store '{}' of namespace '{}' ({} document(s)) into the embedding index",
                            definition.name(), namespace.value(), documents);
                }
            } catch (RuntimeException e) {
                log.warn("Vector store '{}' of namespace '{}' was not imported: {}",
                        definition.name(), namespace.value(), e.getMessage());
            }
        }
    }

    private int importStore(VectorStoreDefinition definition, List<LegacyChunk> chunks, EmbeddingIndex index,
                            String embeddingModel) {
        Map<String, List<LegacyChunk>> byFile = new LinkedHashMap<>();
        for (LegacyChunk chunk : chunks) {
            if (chunk.embedding() != null && chunk.embedding().length > 0) {
                byFile.computeIfAbsent(chunk.fileId() == null ? "unknown" : chunk.fileId(), f -> new ArrayList<>()).add(chunk);
            }
        }
        Optional<UserId> owner = definition.owner();
        List<EntityRef> imported = new ArrayList<>();
        for (Map.Entry<String, List<LegacyChunk>> file : byFile.entrySet()) {
            EntityRef ref = EntityRef.of(EntityType.DOCUMENT, definition.key(), file.getKey());
            List<EmbeddingChunk> embedded = file.getValue().stream()
                    .filter(c -> c.text() != null && !c.text().isBlank())
                    .map(c -> new EmbeddingChunk(c.id(), c.ordinal(), c.text(), c.metadata(), c.embedding()))
                    .toList();
            if (embedded.isEmpty()) {
                continue;
            }
            try {
                index.replace(ref, owner, "imported", embeddingModel, embedded);
            } catch (IllegalArgumentException e) {
                log.warn("Document '{}' of vector store '{}' was not imported: {}", file.getKey(), definition.name(),
                        e.getMessage());
                continue;
            }
            imported.add(ref);
        }
        // Listed last: a store that lists anything counts as imported.
        imported.forEach(ref -> repositories.memberRepository().save(definition.name(), ref));
        return imported.size();
    }

    /**
     * The registered store behind an old file or table name — those were the store's name made safe — or,
     * for a store nobody registered, one registered now on the default settings; a {@code session-} name is
     * a chat's store.
     */
    private VectorStoreDefinition definitionFor(String stem) {
        VectorStoreDefinitionRepository definitionRepository = repositories.definitionRepository();
        Optional<VectorStoreDefinition> registered = definitionRepository.findById(stem)
                .or(() -> definitionRepository.findAll().stream()
                        .filter(d -> safe(d.key()).equals(safe(stem)))
                        .findFirst());
        if (registered.isPresent()) {
            return registered.get();
        }
        StoreScope scope = ChatStorePolicy.nameSession(stem).flatMap(LegacyImport::session)
                .orElse(StoreScope.GLOBAL);
        return definitionRepository.saveIfAbsent(VectorStoreDefinition.fromTemplate(stem, templateCatalog.defaultTemplate(),
                scope, Optional.empty()));
    }

    private static Optional<StoreScope> session(String value) {
        try {
            return Optional.of(StoreScope.session(SessionId.of(value)));
        } catch (IllegalArgumentException notAnId) {
            return Optional.empty();
        }
    }

    private static String safe(String name) {
        return name.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_]", "_");
    }
}
