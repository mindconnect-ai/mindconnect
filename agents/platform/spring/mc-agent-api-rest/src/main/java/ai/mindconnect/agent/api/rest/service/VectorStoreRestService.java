package ai.mindconnect.agent.api.rest.service;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.tool.port.out.DocumentTextReader;
import ai.mindconnect.agent.tools.vector.FileTextReader;
import ai.mindconnect.filestore.domain.FileId;
import ai.mindconnect.filestore.domain.StoredFile;
import ai.mindconnect.filestore.port.out.FileStore;
import ai.mindconnect.vectorstore.domain.EntityRef;
import ai.mindconnect.vectorstore.domain.EntitySelector;
import ai.mindconnect.vectorstore.domain.IndexDefinition;
import ai.mindconnect.vectorstore.domain.IndexView;
import ai.mindconnect.vectorstore.domain.IndexedEntity;
import ai.mindconnect.vectorstore.domain.MetadataFilter;
import ai.mindconnect.vectorstore.domain.TextChunk;
import ai.mindconnect.vectorstore.domain.VectorStoreDefinition;
import ai.mindconnect.vectorstore.domain.VectorStoreSpec;
import ai.mindconnect.vectorstore.domain.VectorStoreTemplate;
import ai.mindconnect.vectorstore.port.in.VectorStore;
import ai.mindconnect.vectorstore.port.in.VectorStoreService;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Vector-store operations for the REST API and the admin UI, over the
 * {@link VectorStoreService}: template and store CRUD, text search, chunk
 * upsert, and the ingestion of uploads — through the template's ingestion
 * workflow where it names one ({@link IngestionWorkflowExecution}).
 *
 * <p>Vector stores and the workflow engine are optional in a host
 * application; methods throw {@link NotConfiguredException} when the
 * capability is absent instead of failing the context at startup.
 */
@Service
public class VectorStoreRestService {

    /**
     * One search result — the entity it belongs to, the chunk's content and
     * score, without the raw embedding.
     *
     * @param entityType {@code file} for a stored file, {@code document} for text of this store alone, …
     * @param entityId   the file's id, the document's id, …
     */
    public record Hit(String entityType, String source, String container, String entityId, String chunkId,
                      int ordinal, String text, Map<String, String> metadata, double score) {}

    /** One entity a store lists, as the index has it. */
    public record Entry(String entityType, String source, String container, String entityId, String owner,
                        String version, long chunks) {}

    /** The outcome of writing a document: its id and how many chunks it has now. */
    public record UpsertedDocument(String id, long chunks) {}

    /** What a password is shown as. */
    private static final String MASK = "***";

    private final ObjectProvider<VectorStoreService> storesProvider;
    private final ObjectProvider<FileStore> fileStoreProvider;
    private final Path uploadBase;
    /** How an upload becomes the text that is ingested, as {@code vector_ingest_file} reads a file. */
    private final FileTextReader fileText;
    private final IngestionWorkflowExecution ingestionWorkflow;

    public VectorStoreRestService(ObjectProvider<VectorStoreService> storesProvider,
                                  ObjectProvider<FileStore> fileStoreProvider,
                                  @Value("${mindconnect.tools.base-dir:#{systemProperties['user.home']}}")
                                  String toolsBaseDir,
                                  ObjectProvider<DocumentTextReader> documentReader,
                                  IngestionWorkflowExecution ingestionWorkflow) {
        // The app's own reader, if it has one, before the ones on the class path: Tika's where
        // mc-agent-tools-document is there, plain text otherwise.
        this.fileText = FileTextReader.chained(Optional.ofNullable(documentReader.getIfAvailable()));
        this.storesProvider = storesProvider;
        this.fileStoreProvider = fileStoreProvider;
        this.uploadBase = Path.of(toolsBaseDir).toAbsolutePath().normalize();
        this.ingestionWorkflow = ingestionWorkflow;
    }

    public List<VectorStoreTemplate> templates() {
        return stores().findTemplates();
    }

    public Optional<VectorStoreTemplate> template(String name) {
        return stores().findTemplate(name);
    }

    /** @throws ai.mindconnect.common.StaleVersionException when it was saved by someone else meanwhile */
    public VectorStoreTemplate saveTemplate(VectorStoreTemplate template) {
        return stores().saveTemplate(template);
    }

    public void deleteTemplate(String name) {
        stores().deleteTemplate(name);
    }

    /** The indexes, each without its password. */
    public List<IndexView> indexes() {
        return stores().findIndexes().stream().map(VectorStoreRestService::withoutPassword).toList();
    }

    public Optional<IndexView> index(String name) {
        return stores().findIndex(name).map(VectorStoreRestService::withoutPassword);
    }

    /** Saves an index definition; a missing password keeps the one stored under that name. */
    public IndexView saveIndex(IndexDefinition index) {
        VectorStoreService vs = stores();
        // A password belongs to a database of the index's own: without a URL there is none to keep.
        if (index.url().isEmpty()) {
            index = index.withPassword(null);
        } else if (index.password().isEmpty() || index.password().get().equals(MASK)) {
            String name = index.name();
            index = index.withPassword(vs.findIndex(name).filter(i -> !i.builtIn())
                    .flatMap(i -> i.definition().password()).orElse(null));
        }
        return withoutPassword(vs.saveIndex(index));
    }

    /** @return false for a built-in index the namespace did not redefine — there is nothing to delete */
    public boolean deleteIndex(String name) {
        return stores().deleteIndex(name);
    }

    /** Where the application's own database is; empty when it runs without one. */
    public Optional<String> systemDatabase() {
        return stores().systemDatabase();
    }

    private static IndexView withoutPassword(IndexView view) {
        IndexDefinition definition = view.definition();
        return new IndexView(definition.withPassword(definition.password().map(p -> MASK).orElse(null)),
                view.builtIn(), view.location());
    }

    public List<VectorStoreDefinition> definitions() {
        return stores().findDefinitions();
    }

    public Optional<VectorStoreDefinition> definition(String name) {
        return stores().findDefinition(name);
    }

    /** The store as it works, registered or not. */
    public VectorStore store(String name) {
        return stores().get(name);
    }

    public Optional<VectorStoreDefinition> createStore(String name, String template) {
        stores().getOrCreate(name.trim(), VectorStoreSpec.of().withTemplate(template));
        return stores().findDefinition(name.trim());
    }

    /**
     * Deletes the store: its documents leave the index, the stored files it
     * listed stay there for the other stores and chats that list them.
     */
    public void deleteStore(String name) {
        stores().deleteDefinition(name);
    }

    public List<Hit> search(String storeName, String query, int topK, double minScore) {
        return search(storeName, query, topK, minScore, Optional.empty(), List.of());
    }

    /** The top hits among the entries {@code entities} picks (empty for all), passing {@code filters}. */
    public List<Hit> search(String storeName, String query, int topK, double minScore,
                            Optional<List<EntitySelector>> entities, List<MetadataFilter> filters) {
        VectorStore store = stores().get(storeName);
        Optional<Set<EntityRef>> within = entities.map(store::select);
        return store.search(query, topK, within, filters).stream()
                .filter(h -> h.score() >= minScore)
                .map(h -> new Hit(h.ref().type().wireName(), h.ref().source(), h.ref().container(), h.ref().id(),
                        h.chunk().id(), h.chunk().ordinal(), h.chunk().text(), h.chunk().metadata(), h.score()))
                .toList();
    }

    public List<Entry> entries(String storeName) {
        return stores().get(storeName).findIndexedMembers().stream()
                .map(VectorStoreRestService::entry)
                .toList();
    }

    static Entry entry(IndexedEntity e) {
        return new Entry(e.ref().type().wireName(), e.ref().source(), e.ref().container(), e.ref().id(),
                e.owner().map(UserId::value).orElse(null), e.version(), e.chunks());
    }

    /**
     * Takes the entries with id {@code entityId} off the store. A document of the
     * store leaves the index with it; a stored file stays for the other stores
     * that list it.
     *
     * @return how many were removed
     */
    public int removeEntry(String storeName, String entityId) {
        VectorStore store = stores().get(storeName);
        int removed = 0;
        for (EntityRef ref : store.members()) {
            if (ref.id().equals(entityId)) {
                store.removeMember(ref);
                removed++;
            }
        }
        return removed;
    }

    /**
     * Writes a document of the store — text with no file behind it — replacing
     * what the document had; the same chunks again are not embedded again.
     */
    public UpsertedDocument upsertDocument(String storeName, String id, List<TextChunk> chunks) {
        VectorStore store = stores().getOrCreate(storeName, VectorStoreSpec.of());
        return new UpsertedDocument(id, store.index(store.documentRef(id), TextChunk.versionOf(chunks), chunks));
    }

    /**
     * Adds a document to the store: the template's ingestion workflow when it
     * names one, else the built-in direct ingestion (800/400 chunking).
     * Returns a human-readable summary.
     */
    public String ingestUpload(String storeName, String fileName, InputStream content) throws IOException {
        return ingestUpload(storeName, fileName, null, content, null);
    }

    /**
     * Like {@link #ingestUpload(String, String, InputStream)}: with a file
     * store the upload is kept there first, as {@code uploader}'s file, and
     * enters the store as that stored file — listed under Files, indexed once,
     * attachable to chats. Without one it is a document of the store.
     */
    public String ingestUpload(String storeName, String fileName, String contentType, InputStream content,
                               UserId uploader) throws IOException {
        FileStore fs = fileStoreProvider.getIfAvailable();
        if (fs != null) {
            StoredFile stored = fs.save(fileName == null ? "upload.bin" : fileName, contentType, content, uploader == null ? null : uploader.value());
            return ingestStoredFile(storeName, stored.id().value(), uploader);
        }
        String safeName = Path.of(fileName == null ? "upload.bin" : fileName)
                .getFileName().toString().replaceAll("[^A-Za-z0-9._ -]", "_");
        Path dir = uploadBase.resolve("vector-store-uploads")
                .resolve(storeName.replaceAll("[^A-Za-z0-9._-]", "-"));
        Files.createDirectories(dir);
        Path target = dir.resolve(safeName);
        Files.copy(content, target, StandardCopyOption.REPLACE_EXISTING);

        return ingest(storeName, safeName, target, null);
    }

    /**
     * A spooled file into the store, as a stored file
     * when {@code stored} is given (indexed once under its id, only listed when
     * it is indexed already), else as a document of the store named by the
     * file name.
     */
    private String ingest(String storeName, String safeName, Path target, StoredFile stored) throws IOException {
        VectorStore store = stores().getOrCreate(storeName, VectorStoreSpec.of());
        EntityRef ref = stored != null ? EntityRef.file(stored.id().value()) : store.documentRef(safeName);
        if (stored != null && store.isIndexed(ref)) {
            store.addMember(ref);
            return safeName + ": already indexed, now listed in '" + storeName + "'.";
        }
        Optional<String> workflowName = store.definition().ingestionWorkflow();
        if (workflowName.isPresent()) {
            Map<String, Object> params = new java.util.HashMap<>();
            params.put("file", uploadBase.relativize(target).toString());
            params.put("store", storeName);
            if (stored != null) {
                params.put("file_id", stored.id().value());
            }
            return safeName + ": " + ingestionWorkflow.run(workflowName.get(), params);
        }
        // A stored file never changes: embedded again only when the chunker does; an upload whenever its text does too.
        return store.ingest(ref, safeName, fileText.read(target));
    }

    /**
     * Like {@link #ingestUpload}, for a file already in the {@link FileStore}
     * that {@code reader} may read ({@link StoredFile#readableBy}). Anyone
     * else's file is reported like a missing one: ingesting it would put its
     * content into a store the reader can search.
     */
    public String ingestStoredFile(String storeName, String fileId, UserId reader) throws IOException {
        FileStore fs = fileStoreProvider.getIfAvailable();
        if (fs == null) throw new NotConfiguredException("File store");
        StoredFile stored = fs.find(FileId.of(fileId)).filter(file -> file.readableBy(reader == null ? null : reader.value())).orElseThrow(() ->
                new IllegalArgumentException("No such file: " + fileId));
        String safeName = Path.of(stored.name() == null ? "upload.bin" : stored.name())
                .getFileName().toString().replaceAll("[^A-Za-z0-9._ -]", "_");
        Path dir = uploadBase.resolve("vector-store-uploads").resolve(storeName.replaceAll("[^A-Za-z0-9._-]", "-"));
        Files.createDirectories(dir);
        Path target = dir.resolve(safeName);
        try (InputStream content = fs.content(stored.id())) {
            Files.copy(content, target, StandardCopyOption.REPLACE_EXISTING);
        }
        return ingest(storeName, safeName, target, stored);
    }

    private VectorStoreService stores() {
        VectorStoreService vs = storesProvider.getIfAvailable();
        if (vs == null) throw new NotConfiguredException("Vector stores");
        return vs;
    }
}
