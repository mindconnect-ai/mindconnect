package ai.mindconnect.agent.api.rest.controller;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import ai.mindconnect.agent.api.rest.controller.VectorStoreApiBodies.CreateStoreRequest;
import ai.mindconnect.agent.api.rest.controller.VectorStoreApiBodies.DocumentRequest;
import ai.mindconnect.agent.api.rest.controller.VectorStoreApiBodies.IngestRequest;
import ai.mindconnect.agent.api.rest.controller.VectorStoreApiBodies.IngestResult;
import ai.mindconnect.agent.api.rest.controller.VectorStoreApiBodies.SearchRequest;
import ai.mindconnect.agent.api.rest.controller.VectorStoreApiBodies.StoreView;
import ai.mindconnect.agent.api.service.ApiList;
import ai.mindconnect.agent.api.service.vectorstore.VectorStoreApiService;
import ai.mindconnect.agent.api.service.vectorstore.VectorStoreContentService;
import ai.mindconnect.agent.api.service.vectorstore.VectorStoreContents;
import ai.mindconnect.common.Page;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.starter.session.SessionAutoConfiguration;
import ai.mindconnect.common.NotFoundException;
import ai.mindconnect.vectorstore.domain.IndexDefinition;
import ai.mindconnect.vectorstore.domain.IndexView;
import ai.mindconnect.vectorstore.domain.VectorStoreTemplate;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.util.List;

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

    private static final int MOST_CHUNKS = 200;

    private final VectorStoreApiService service;
    private final VectorStoreContents contents;
    private final ObjectMapper wire;

    public VectorStoreApiController(ManagementRuntime runtime,
                                    @Qualifier(SessionAutoConfiguration.OBJECT_MAPPER) ObjectMapper json) {
        this.service = new VectorStoreApiService(runtime, new VectorStoreContentService(runtime));
        this.contents = new VectorStoreContents(runtime);
        this.wire = WireJson.of(json);
    }

    // ── Templates ──────────────────────────────────────────────────────────

    @Operation(summary = "List templates")
    @GetMapping("/templates")
    public ApiList<VectorStoreTemplate> templates() {
        return ApiList.of(service.templates());
    }

    @Operation(summary = "Create or replace a template",
            description = "The template of that name is the policy (backend, embedding config, ingestion "
                    + "workflow) copied onto stores at creation. A name in the body is the one in the path or "
                    + "none (400 otherwise). The built-in default template cannot be overwritten.")
    @PutMapping("/templates/{name}")
    public VectorStoreTemplate saveTemplate(@PathVariable String name, @RequestBody ObjectNode template) {
        return service.saveTemplate(named(name, template, VectorStoreTemplate.class));
    }

    @Operation(summary = "Delete a template",
            description = "Existing stores keep their copied settings.")
    @DeleteMapping("/templates/{name}")
    public ResponseEntity<Void> deleteTemplate(@PathVariable String name) {
        service.deleteTemplate(name);
        return ResponseEntity.noContent().build();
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
    public StoreView getStore(@PathVariable String name) {
        return service.getStore(name).map(StoreView::of)
                .orElseThrow(() -> new NotFoundException("There is no vector store '" + name + "'"));
    }

    @Operation(summary = "Create a store",
            description = "Registers (and creates on first use) a global store from a "
                    + "template; the template's settings are copied onto the store. Names starting "
                    + "with session- belong to chat upload stores and are refused (400); an unknown template "
                    + "answers 404.")
    @PostMapping("/stores")
    public StoreView createStore(@RequestBody CreateStoreRequest request) {
        return service.createStore(request.name(), request.template()).map(StoreView::of)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR,
                        "The store '" + request.name() + "' was not there after it was created"));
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
            description = "Defines the index of that name in this namespace — under a built-in name it moves "
                    + "that index. A name in the body is the one in the path or none. The password is stored "
                    + "encrypted; leave it out to keep the stored one. 400 for a definition that does not check out.")
    @PutMapping("/indexes/{name}")
    public IndexView saveIndex(@PathVariable String name, @RequestBody ObjectNode index) {
        return service.saveIndex(named(name, index, IndexDefinition.class));
    }

    /** The body as {@code type}, under the path's name: a name in the body is the path's, or none. */
    private <T> T named(String name, ObjectNode body, Class<T> type) {
        JsonNode given = body.get("name");
        if (given != null && !given.isNull() && !given.asText().equals(name)) {
            throw new IllegalArgumentException("The body names '" + given.asText() + "', the path '" + name + "'");
        }
        try {
            return wire.treeToValue(body.deepCopy().put("name", name), type);
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException(ApiErrorAdvice.unreadableBody(e), e);
        }
    }

    @Operation(summary = "Delete an index",
            description = "Deletes the namespace's definition; a built-in index then follows the server's "
                    + "settings again. 400 for a built-in index the namespace never redefined, 404 for an index "
                    + "there is none of.")
    @DeleteMapping("/indexes/{name}")
    public ResponseEntity<Void> deleteIndex(@PathVariable String name) {
        service.deleteIndex(name);
        return ResponseEntity.noContent().build();
    }

    // ── Ingestion & chunks ─────────────────────────────────────────────────

    @Operation(summary = "Ingest a stored file",
            description = "Pushes a file from the file store (see POST /api/files) through "
                    + "the store's ingestion path — the template's ingestion workflow when "
                    + "configured, built-in extraction + chunking otherwise. Same path as "
                    + "the admin UI's store-page upload. The file must be one the caller may "
                    + "read; any other id answers 404.")
    @PostMapping("/stores/{name}/ingest")
    public IngestResult ingest(@PathVariable String name, @RequestBody IngestRequest request) throws IOException {
        if (request.fileId() == null || request.fileId().isBlank()) {
            throw new IllegalArgumentException("A fileId is needed — upload via POST /api/files first.");
        }
        return new IngestResult(request.fileId(), service.ingest(name, request.fileId()));
    }

    @Operation(summary = "Write a document",
            description = "Embeds the chunks with the store's embedding config and stores them as the "
                    + "document {id} of this store — text with no file behind it — replacing what the "
                    + "document had. The same chunks again are not embedded again.")
    @PutMapping("/stores/{name}/documents/{id}")
    public VectorStoreApiService.UpsertedDocument putDocument(
            @PathVariable String name, @PathVariable String id, @RequestBody DocumentRequest request) {
        return service.putDocument(name, id, request.chunks());
    }

    @Operation(summary = "List the entries",
            description = "The files and documents the store lists, with their chunk counts.")
    @GetMapping("/stores/{name}/entries")
    public ApiList<VectorStoreContentService.Entry> entries(@PathVariable String name) {
        return ApiList.of(service.entries(name));
    }

    @Operation(summary = "List the chunks",
            description = "One page of the chunks the index holds of the store's entries, counted from 0: "
                    + "{items, page, size, total}, each item {entityType, entityId, entryName, chunkId, ordinal, "
                    + "text, metadata}. `entry` narrows to one entry, `q` to chunks whose text contains it; a page "
                    + "past the last is the last, and `size` is at most " + MOST_CHUNKS + ".")
    @GetMapping("/stores/{name}/chunks")
    public Page<VectorStoreContents.Chunk> chunks(@PathVariable String name,
                                                  @RequestParam(required = false) String entry,
                                                  @RequestParam(required = false) String q,
                                                  @RequestParam(defaultValue = "0") int page,
                                                  @RequestParam(defaultValue = "50") int size) {
        return contents.chunks(name, entry, q, Math.max(page, 0), Math.min(Math.max(size, 1), MOST_CHUNKS));
    }

    @Operation(summary = "Remove an entry",
            description = "Takes the file or document off the store. A document leaves the index with "
                    + "it; a stored file stays for the other stores and chats that list it.")
    @DeleteMapping("/stores/{name}/entries/{entityId}")
    public ResponseEntity<Void> removeEntry(@PathVariable String name, @PathVariable String entityId) {
        service.removeEntry(name, entityId);
        return ResponseEntity.noContent().build();
    }

    // ── Search ─────────────────────────────────────────────────────────────

    @Operation(summary = "Semantic search",
            description = "Embeds the query with the store's embedding config and returns "
                    + "the limit most similar chunks of the store's entries with scores (cosine "
                    + "similarity) — among the given entities only (id, plus type/source/container where needed), and passing the metadata filters. "
                    + "A range or list filter on an undeclared key answers 400.")
    @PostMapping("/stores/{name}/search")
    public ApiList<VectorStoreContentService.Hit> search(@PathVariable String name,
                                                         @RequestBody SearchRequest request) {
        return ApiList.of(service.search(name, request.query(), request.limit() == null ? 0 : request.limit(),
                request.entities() == null ? List.of() : request.entities(),
                request.filters() == null ? List.of() : request.filters()));
    }
}
