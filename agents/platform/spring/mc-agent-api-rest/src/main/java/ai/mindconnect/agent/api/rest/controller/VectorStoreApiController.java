package ai.mindconnect.agent.api.rest.controller;

import ai.mindconnect.agent.api.service.ApiList;
import ai.mindconnect.agent.api.service.NotConfiguredException;
import ai.mindconnect.agent.api.rest.controller.VectorStoreApiBodies.CreateStoreRequest;
import ai.mindconnect.agent.api.rest.controller.VectorStoreApiBodies.DocumentRequest;
import ai.mindconnect.agent.api.rest.controller.VectorStoreApiBodies.IngestRequest;
import ai.mindconnect.agent.api.rest.controller.VectorStoreApiBodies.IngestResult;
import ai.mindconnect.agent.api.rest.controller.VectorStoreApiBodies.SearchRequest;
import ai.mindconnect.agent.api.rest.controller.VectorStoreApiBodies.StoreView;
import ai.mindconnect.agent.api.service.vectorstore.VectorStoreApiService;
import ai.mindconnect.agent.api.service.vectorstore.VectorStoreContentService;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.vectorstore.domain.IndexDefinition;
import ai.mindconnect.vectorstore.domain.IndexView;
import ai.mindconnect.vectorstore.domain.VectorStoreTemplate;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.util.List;
import java.util.NoSuchElementException;

/**
 * External REST API for vector stores, a thin shell over {@link VectorStoreApiService}.
 *
 * <p>The vector store service asks the installation's access policy itself, in
 * the request's scope: a store the caller may not read — a chat's upload store
 * of another user, a knowledge base granted to others — is not listed, and
 * reading, filling, searching or deleting it answers 404, like a store that does
 * not exist; what the caller may see but not do answers 403. Ingestion takes
 * only a file the caller may read.
 */
@Tag(name = "Vector Stores", description = "Templates (embedding policy), stores — named lists "
        + "of files and documents whose chunks live once in the namespace's embedding index — "
        + "ingestion, documents, entries and semantic search with entity and metadata filters. "
        + "A store the caller may not read answers 404, one they may not change 403. A chat's upload "
        + "store (session-…) answers only to the chat's user. 503 when vector "
        + "stores are not configured in this application.")
@RestController
@RequestMapping("/api/vector-stores")
public class VectorStoreApiController {

    private final VectorStoreApiService service;

    public VectorStoreApiController(ManagementRuntime runtime) {
        this.service = new VectorStoreApiService(runtime, new VectorStoreContentService(runtime));
    }

    /** The capability isn't configured in this host application. */
    @ExceptionHandler(NotConfiguredException.class)
    public ResponseEntity<String> notConfigured(NotConfiguredException e) {
        return ResponseEntity.status(503).body(e.getMessage());
    }

    /** A store the caller may not read, as one that does not exist. */
    @ExceptionHandler(NoSuchElementException.class)
    public ResponseEntity<String> notFound(NoSuchElementException e) {
        return ResponseEntity.status(404).body(e.getMessage());
    }

    /** A request that does not check out: an unknown template, a chat store's name, a bad filter or index. */
    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<String> badRequest(IllegalArgumentException e) {
        return ResponseEntity.badRequest().body(e.getMessage());
    }

    // ── Templates ──────────────────────────────────────────────────────────

    @Operation(summary = "List templates")
    @GetMapping("/templates")
    public ApiList<VectorStoreTemplate> templates() {
        return ApiList.of(service.templates());
    }

    @Operation(summary = "Create or replace a template",
            description = "The template is the policy (backend, embedding config, ingestion "
                    + "workflow) copied onto stores at creation. The built-in default "
                    + "template cannot be overwritten.")
    @PostMapping("/templates")
    public ResponseEntity<VectorStoreTemplate> saveTemplate(@RequestBody VectorStoreTemplate template) {
        return service.saveTemplate(template).map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.badRequest().build());
    }

    @Operation(summary = "Delete a template",
            description = "Existing stores keep their copied settings.")
    @DeleteMapping("/templates/{name}")
    public ResponseEntity<Void> deleteTemplate(@PathVariable String name) {
        return service.deleteTemplate(name) ? ResponseEntity.noContent().build() : ResponseEntity.badRequest().build();
    }

    // ── Stores ─────────────────────────────────────────────────────────────

    @Operation(summary = "List store instances",
            description = "The stores the caller may read: the knowledge bases granted to them or to everyone, "
                    + "and of the chat upload stores only the caller's own.")
    @GetMapping("/stores")
    public ApiList<StoreView> listStores() {
        return ApiList.of(service.listStores().stream().map(StoreView::of).toList());
    }

    @Operation(summary = "Get a store instance")
    @GetMapping("/stores/{name}")
    public ResponseEntity<StoreView> getStore(@PathVariable String name) {
        return service.getStore(name)
                .map(StoreView::of)
                .map(ResponseEntity::ok)
                .orElse(ResponseEntity.notFound().build());
    }

    @Operation(summary = "Create a store",
            description = "Registers (and creates on first use) a GLOBAL store from a "
                    + "template; the template's settings are copied onto the store. Names starting "
                    + "with session- belong to chat upload stores and are refused (400).")
    @PostMapping("/stores")
    public ResponseEntity<StoreView> createStore(@RequestBody CreateStoreRequest request) {
        if (request.name() == null || request.name().isBlank()) {
            return ResponseEntity.badRequest().build();
        }
        return service.createStore(request.name(), request.template())
                .map(StoreView::of)
                .map(ResponseEntity::ok)
                .orElse(ResponseEntity.internalServerError().build());
    }

    @Operation(summary = "Delete a store registration",
            description = "Removes the store and its list; the chunks of stored files stay in the "
                    + "embedding index for the other stores that list them.")
    @DeleteMapping("/stores/{name}")
    public ResponseEntity<Void> deleteStore(@PathVariable String name) {
        service.deleteStore(name);
        return ResponseEntity.noContent().build();
    }

    // ── Indexes ────────────────────────────────────────────────────────────

    @Operation(summary = "List the indexes",
            description = "Where the stores' chunks are kept: the built-in 'default' and 'chat-uploads' indexes "
                    + "and the namespace's own — pgvector tables, in the application's database or one of their "
                    + "own, or files. Passwords are never returned.")
    @GetMapping("/indexes")
    public ApiList<IndexView> indexes() {
        return ApiList.of(service.indexes());
    }

    @Operation(summary = "Save an index",
            description = "Defines an index of this namespace — under a built-in name it moves that index. "
                    + "The password is stored encrypted; leave it out to keep the stored one. 400 for a "
                    + "definition that does not check out.")
    @PostMapping("/indexes")
    public ResponseEntity<IndexView> saveIndex(@RequestBody IndexDefinition index) {
        return ResponseEntity.ok(service.saveIndex(index));
    }

    @Operation(summary = "Delete an index",
            description = "Deletes the namespace's definition; a built-in index then follows the server's "
                    + "settings again. 400 for a built-in index the namespace never redefined.")
    @DeleteMapping("/indexes/{name}")
    public ResponseEntity<Void> deleteIndex(@PathVariable String name) {
        return service.deleteIndex(name) ? ResponseEntity.noContent().build() : ResponseEntity.badRequest().build();
    }

    // ── Ingestion & chunks ─────────────────────────────────────────────────

    @Operation(summary = "Ingest a stored file",
            description = "Pushes a file from the file store (see POST /api/files) through "
                    + "the store's ingestion path — the template's ingestion workflow when "
                    + "configured, built-in extraction + chunking otherwise. Same path as "
                    + "the admin UI's store-page upload. The file must be one the caller may "
                    + "read; any other id answers 404.")
    @PostMapping("/stores/{name}/ingest")
    public ResponseEntity<IngestResult> ingest(@PathVariable String name,
                                               @RequestBody IngestRequest request) throws IOException {
        if (request.fileId() == null || request.fileId().isBlank()) {
            return ResponseEntity.badRequest().build();
        }
        try {
            String summary = service.ingest(name, request.fileId());
            return ResponseEntity.ok(new IngestResult(request.fileId(), summary));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.notFound().build();
        }
    }

    @Operation(summary = "Write a document",
            description = "Embeds the chunks with the store's embedding config and stores them as the "
                    + "document {id} of this store — text with no file behind it — replacing what the "
                    + "document had. The same chunks again are not embedded again.")
    @PutMapping("/stores/{name}/documents/{id}")
    public ResponseEntity<VectorStoreApiService.UpsertedDocument> putDocument(
            @PathVariable String name, @PathVariable String id, @RequestBody DocumentRequest request) {
        return service.putDocument(name, id, request.chunks()).map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.badRequest().build());
    }

    @Operation(summary = "List the entries",
            description = "The files and documents the store lists, with their chunk counts.")
    @GetMapping("/stores/{name}/entries")
    public ApiList<VectorStoreContentService.Entry> entries(@PathVariable String name) {
        return ApiList.of(service.entries(name));
    }

    @Operation(summary = "Remove an entry",
            description = "Takes the file or document off the store. A document leaves the index with "
                    + "it; a stored file stays for the other stores and chats that list it.")
    @DeleteMapping("/stores/{name}/entries/{entityId}")
    public ResponseEntity<Void> removeEntry(@PathVariable String name, @PathVariable String entityId) {
        return service.removeEntry(name, entityId) == 0
                ? ResponseEntity.notFound().build() : ResponseEntity.noContent().build();
    }

    // ── Search ─────────────────────────────────────────────────────────────

    @Operation(summary = "Semantic search",
            description = "Embeds the query with the store's embedding config and returns "
                    + "the topK most similar chunks of the store's entries with scores (cosine "
                    + "similarity) — among the given entities only (id, plus type/source/container where needed), and passing the metadata filters. "
                    + "A range or list filter on an undeclared key answers 400.")
    @PostMapping("/stores/{name}/search")
    public ResponseEntity<ApiList<VectorStoreContentService.Hit>> search(@PathVariable String name,
                                                                  @RequestBody SearchRequest request) {
        if (request.query() == null || request.query().isBlank()) {
            return ResponseEntity.badRequest().build();
        }
        return ResponseEntity.ok(ApiList.of(service.search(name, request.query(), request.topK() == null ? 0 : request.topK(),
                request.entities() == null ? List.of() : request.entities(),
                request.filters() == null ? List.of() : request.filters())));
    }
}
