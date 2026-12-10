package ai.mindconnect.agent.tools.vector;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.port.in.AccessGuard;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.ToolOutput;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.tool.domain.ToolCallScope;
import ai.mindconnect.agent.tool.port.out.ServiceToolFactory;
import ai.mindconnect.agent.tool.port.out.ToolEnvironment;
import ai.mindconnect.llm.gateway.port.in.LlmEmbeddingGateway;
import ai.mindconnect.vectorstore.domain.EmbeddingHit;
import ai.mindconnect.vectorstore.domain.EntityRef;
import ai.mindconnect.vectorstore.domain.EntitySelector;
import ai.mindconnect.vectorstore.domain.EntityType;
import ai.mindconnect.vectorstore.domain.MetadataFilter;
import ai.mindconnect.vectorstore.domain.StoreScope;
import ai.mindconnect.vectorstore.domain.TextChunk;
import ai.mindconnect.vectorstore.domain.VectorStoreCaller;
import ai.mindconnect.vectorstore.domain.VectorStoreSpec;
import ai.mindconnect.vectorstore.port.in.VectorStore;
import ai.mindconnect.vectorstore.port.in.VectorStoreService;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
/**
 * The three knowledge tools over the {@link VectorStoreService}. All of them take a
 * {@code store} name — a chat session id, an agent knowledge base, whatever
 * the caller scopes — and speak text only; embedding happens inside.
 *
 * <ul>
 *   <li>{@code vector_upsert} — embeds one file's or document's chunks and
 *       lists it in a store, replacing what a document had (unless the text is
 *       the same, which is not embedded again); a stored file that is indexed
 *       already is only listed</li>
 *   <li>{@code vector_search} — embeds the query, returns the top chunks of
 *       the store's entities with score and provenance, optionally among some
 *       entries only and by metadata</li>
 *   <li>{@code vector_delete_file} — takes one file or document off a store</li>
 * </ul>
 *
 * <p>A store only lists entities; their chunks live once in the namespace's
 * embedding index. A {@code file_id} of type {@code file} is a stored file's
 * id — attached to three chats it is embedded once; of type {@code document}
 * (the default) it names text that belongs to this store alone.
 */
public final class VectorTools {

    private VectorTools() {}

    /**
     * Shared group and availability of the knowledge tools: offered where the runtime has vector stores
     * and an embedding model for them — without one every upsert and search would fail.
     */
    abstract static class BaseFactory extends ServiceToolFactory<VectorStoreService> {

        // Set by bind() — on the thread that warms the tools up — and read on any other: volatile.
        private volatile boolean embeds;
        /** Where the installation's access guard is looked up, at each tool made; none until the bind. */
        private volatile ToolEnvironment environment;

        BaseFactory() {
            super(VectorStoreService.class, "mc-vector-store's VectorStorePlugin");
        }

        @Override public String group() { return "knowledge"; }

        @Override public void bind(ToolEnvironment env) {
            super.bind(env);
            embeds = env.get(LlmEmbeddingGateway.class).isPresent();
            environment = env;
        }

        /** The installation's access guard; {@code null} where there is none, and nothing beyond the chat rule is asked. */
        protected AccessGuard guard() {
            ToolEnvironment env = environment;
            return env == null ? null : env.get(AccessGuard.class).orElse(null);
        }

        @Override public boolean isAvailable() { return super.isAvailable() && embeds; }

        /** Without an embedding model first: then the vector stores could do nothing even where they are. */
        @Override public String unavailableBecause() {
            return embeds ? super.unavailableBecause() : "the runtime provides no "
                    + LlmEmbeddingGateway.class.getSimpleName() + " — the vector stores need an embedding model";
        }
    }

    public static final class UpsertFactory extends BaseFactory {
        @Override public String name() { return UpsertTool.NAME; }
        @Override public Tool create(ToolBinding binding, Optional<ToolCallScope> caller) {
            return new UpsertTool(service(), caller.orElse(ToolCallScope.NONE), guard());
        }
    }

    public static final class SearchFactory extends BaseFactory {
        @Override public String name() { return SearchTool.NAME; }
        @Override public Tool create(ToolBinding binding, Optional<ToolCallScope> caller) {
            return new SearchTool(service(), caller.orElse(ToolCallScope.NONE), guard());
        }
    }

    public static final class DeleteFileFactory extends BaseFactory {
        @Override public String name() { return DeleteFileTool.NAME; }
        @Override public Tool create(ToolBinding binding, Optional<ToolCallScope> caller) {
            return new DeleteFileTool(service(), caller.orElse(ToolCallScope.NONE), guard());
        }
    }

    record UpsertTool(VectorStoreService service, ToolCallScope callScope, AccessGuard guard) implements Tool {
        public static final String NAME = "vector_upsert";

        /** Changes what a vector store holds, which everyone who searches it reads. */
        @Override
        public boolean needsApproval() {
            return true;
        }

        private Map<String, Object> parametersSchema() {
            Map<String, Object> chunk = Map.of("type", "object",
                    "properties", Map.of(
                            "text", Map.of("type", "string"),
                            "title", Map.of("type", "string")),
                    "required", List.of("text"));
            return schema(Map.of(
                    "store", Map.of("type", "string", "description", "Vector store name."),
                    "template", Map.of("type", "string", "description",
                            "Template for creating the store if it does not exist yet (default: 'default')."),
                    "scope", Map.of("type", "string", "enum", List.of("global", "session", "agent"),
                            "description", "Lifecycle of a NEWLY created store: global (default), "
                                    + "session (tied to this chat session) or agent."),
                    "file_id", Map.of("type", "string", "description", "Id of the source file/document."),
                    "name", Map.of("type", "string", "description",
                            "How hits name the source — a stored file's name, say. Defaults to file_id."),
                    "type", Map.of("type", "string", "enum", List.of("document", "file"), "description",
                            "What file_id names: 'file' for a stored file's id (file-…), shared with every "
                                    + "store that lists it and never replaced once indexed; 'document' "
                                    + "(default) for text of this store alone."),
                    "chunks", Map.of("type", "array", "items", chunk)),
                    List.of("store", "file_id", "chunks"));
        }

        @Override
        public ToolDefinition definition() {
            return new ToolDefinition(NAME, "Embeds text chunks and stores them in a vector store, replacing all previous "
                    + "chunks of the same file_id. Chunks are objects with 'text' and an optional "
                    + "'title' (e.g. the section heading). Use vector_search to retrieve them later. "
                    + "A stored file (type 'file') that is indexed already is only listed in the store: "
                    + "its indexed text is shared with other stores and chats and is not replaced.", parametersSchema());
        }

        @Override
        public ToolOutput execute(ToolCall call) {
            return ToolOutput.ok(execute(call.arguments()));
        }

        public String execute(Map<String, Object> arguments) {
            String storeName = str(arguments, "store");
            String fileId = str(arguments, "file_id");
            if (storeName == null || fileId == null
                    || !(arguments.get("chunks") instanceof List<?> rawChunks) || rawChunks.isEmpty()) {
                return "Error: 'store', 'file_id' and a non-empty 'chunks' array are required.";
            }
            String denied = refusedStore(service, storeName, callScope, guard, AccessAction.WRITE);
            if (denied != null) {
                return denied;
            }
            List<String> texts = new ArrayList<>();
            List<String> titles = new ArrayList<>();
            for (Object raw : rawChunks) {
                if (!(raw instanceof Map<?, ?> map) || !(map.get("text") instanceof String text)
                        || text.isBlank()) {
                    return "Error: every chunk needs a non-blank 'text' (chunk "
                            + (texts.size() + 1) + " has none).";
                }
                texts.add(text);
                titles.add(map.get("title") instanceof String t ? t : "");
            }
            try {
                String name = str(arguments, "name") == null ? fileId : str(arguments, "name");
                List<TextChunk> chunks = new ArrayList<>(texts.size());
                for (int i = 0; i < texts.size(); i++) {
                    Map<String, String> metadata = titles.get(i).isBlank()
                            ? Map.of("file", name)
                            : Map.of("file", name, "title", titles.get(i));
                    chunks.add(TextChunk.of(texts.get(i)).withMetadata(metadata));
                }
                Optional<StoreScope> scope = scope(str(arguments, "scope"), callScope);
                if (scope.isEmpty()) {
                    return "Error: scope '" + str(arguments, "scope") + "' needs a chat session or an agent "
                            + "to tie the store to, and this call has none.";
                }
                VectorStore store = service.getOrCreate(storeName, VectorStoreSpec.of()
                        .withTemplate(str(arguments, "template"))
                        .withScope(scope.get())
                        .withCaller(caller(callScope)));
                EntityRef ref = "file".equals(str(arguments, "type"))
                        ? EntityRef.file(fileId)
                        : store.documentRef(fileId);
                // A stored file is one entry, shared by every store and chat that
                // lists it, and its text is the file's: once indexed, a call only
                // lists it here — it never replaces what the others find.
                if (ref.type() == EntityType.FILE && store.isIndexed(ref)) {
                    store.addMember(ref);
                    return "File '" + fileId + "' is already indexed — listed in store '" + storeName
                            + "'; its indexed text stays as it is, the chunks given were not stored.";
                }
                long stored = store.index(ref, TextChunk.versionOf(chunks), chunks);
                return "Stored " + stored + " chunk(s) for file '" + fileId + "' in store '" + storeName + "'.";
            } catch (RuntimeException e) {
                return "Error: vector_upsert failed: " + e.getMessage();
            }
        }
    }

    record SearchTool(VectorStoreService service, ToolCallScope callScope, AccessGuard guard) implements Tool {
        public static final String NAME = "vector_search";

        @Override
        public ToolDefinition definition() {
            return new ToolDefinition(NAME, "Semantic search over a vector store: embeds the query and returns the most "
                    + "similar stored chunks with their source file and score. "
                    + "USE THIS to find a passage in a long document, across several files at once, "
                    + "or in a knowledge store by name; omit 'store' for the files the user attached "
                    + "to this chat. An attached file the prompt names with a path is on the "
                    + "filesystem as well: file_read and the document tools open it, and that is the "
                    + "better way when the exact content, the structure or a whole short file is what "
                    + "the question needs. Only a file without a path can be read by search alone.", schema(Map.of(
                    "store", Map.of("type", "string", "description",
                            "Vector store name. Omit to search this chat session's upload store "
                                    + "(files the user attached to the conversation)."),
                    "query", Map.of("type", "string", "description", "What to look for."),
                    "top_k", Map.of("type", "integer", "description", "Max results (default 5)."),
                    "entities", Map.of("type", "array", "items", Map.of("type", "object",
                                    "properties", Map.of(
                                            "id", Map.of("type", "string"),
                                            "type", Map.of("type", "string", "description",
                                                    "file, document, mail, calendar-event, todo, …"),
                                            "source", Map.of("type", "string"),
                                            "container", Map.of("type", "string")),
                                    "required", List.of("id")),
                            "description", "Search only these entries of the store — files, documents, mail, … "
                                    + "— as a hit names them: the id, plus type, source or container where the id "
                                    + "alone is ambiguous. Omit for all."),
                    "where", Map.of("type", "object", "additionalProperties", Map.of("type", "string"),
                            "description", "Only chunks whose metadata has these values, e.g. {\"title\": \"Pricing\"}.")),
                    List.of("query")));
        }

        @Override
        public ToolOutput execute(ToolCall call) {
            return ToolOutput.ok(execute(call.arguments()));
        }

        public String execute(Map<String, Object> arguments) {
            String storeName = str(arguments, "store");
            String query = str(arguments, "query");
            if (query == null) {
                return "Error: 'query' is required.";
            }
            if (storeName == null) {
                // The chat's store, not the session's own: a sub-agent's session
                // has no uploads — the files were attached to the chat above it.
                Optional<SessionId> chat = callScope.rootSessionId().or(callScope::sessionId);
                if (chat.isEmpty()) {
                    return "Error: no 'store' given and no chat session to default to.";
                }
                storeName = service.chatStoreName(chat.get());
            }
            String denied = refusedStore(service, storeName, callScope, guard, AccessAction.USE);
            if (denied != null) {
                return denied;
            }
            int topK = clamp(arguments.get("top_k"), 5, 20);
            try {
                VectorStore store = service.get(storeName);
                Optional<Set<EntityRef>> within = Optional.empty();
                if (arguments.get("entities") instanceof List<?> entities && !entities.isEmpty()) {
                    within = Optional.of(store.select(entities.stream().map(VectorTools::selector).toList()));
                }
                List<MetadataFilter> filters = new ArrayList<>();
                if (arguments.get("where") instanceof Map<?, ?> where) {
                    where.forEach((k, v) -> filters.add(new MetadataFilter(String.valueOf(k), MetadataFilter.Op.EQ,
                            List.of(String.valueOf(v)))));
                }
                List<EmbeddingHit> hits = store.search(query, topK, within, filters);
                if (hits.isEmpty()) {
                    return "No results in store '" + storeName + "'. It may be empty — ingest "
                            + "documents first (vector_upsert / the file-ingestion workflow).";
                }
                StringBuilder out = new StringBuilder("Top " + hits.size() + " result(s) from '"
                        + storeName + "':\n");
                int rank = 1;
                for (EmbeddingHit hit : hits) {
                    String title = hit.chunk().metadata().getOrDefault("title", "");
                    out.append(rank++).append(". [").append(String.format("%.3f", hit.score()))
                            .append("] ").append(hit.chunk().metadata().getOrDefault("file", hit.ref().id()));
                    if (!title.isBlank()) {
                        out.append(" — ").append(title);
                    }
                    out.append(" (").append(EntitySelector.describe(hit.ref())).append(')');
                    out.append('\n').append(truncate(hit.chunk().text())).append("\n\n");
                }
                return out.toString().stripTrailing();
            } catch (RuntimeException e) {
                return "Error: vector_search failed: " + e.getMessage();
            }
        }
    }

    record DeleteFileTool(VectorStoreService service, ToolCallScope callScope, AccessGuard guard) implements Tool {
        public static final String NAME = "vector_delete_file";

        /** Takes an entry off a vector store, which everyone who searches it reads. */
        @Override
        public boolean needsApproval() {
            return true;
        }

        @Override
        public ToolDefinition definition() {
            return new ToolDefinition(NAME, "Takes one file or document off a vector store. A stored file stays searchable "
                    + "in the other stores and chats that list it.", schema(Map.of(
                    "store", Map.of("type", "string"),
                    "file_id", Map.of("type", "string")),
                    List.of("store", "file_id")));
        }

        @Override
        public ToolOutput execute(ToolCall call) {
            return ToolOutput.ok(execute(call.arguments()));
        }

        public String execute(Map<String, Object> arguments) {
            String storeName = str(arguments, "store");
            String fileId = str(arguments, "file_id");
            if (storeName == null || fileId == null) {
                return "Error: 'store' and 'file_id' are required.";
            }
            String denied = refusedStore(service, storeName, callScope, guard, AccessAction.WRITE);
            if (denied != null) {
                return denied;
            }
            try {
                VectorStore store = service.get(storeName);
                int removed = 0;
                for (EntityRef member : store.members()) {
                    if (member.id().equals(fileId)) {
                        store.removeMember(member);
                        removed++;
                    }
                }
                return removed == 0 ? "Store '" + storeName + "' does not list '" + fileId + "'."
                        : "Removed file '" + fileId + "' from store '" + storeName + "'.";
            } catch (RuntimeException e) {
                return "Error: vector_delete_file failed: " + e.getMessage();
            }
        }
    }

    /**
     * Who calls, as the vector stores see it: the call's user counts only inside a chat — a call
     * outside any chat acts as a fixed {@code workflow} user, a name a real account may have — and the
     * chats are the call's session and the top of its sub-agent chain.
     */
    static VectorStoreCaller caller(ToolCallScope scope) {
        Set<SessionId> chats = new LinkedHashSet<>();
        scope.sessionId().ifPresent(chats::add);
        scope.rootSessionId().ifPresent(chats::add);
        Optional<UserId> user = scope.inSession() ? scope.userId() : Optional.empty();
        return VectorStoreCaller.of(user, chats);
    }

    /**
     * The tool's error text when {@code caller} may not reach the store, else {@code null}. A knowledge
     * base is then the installation's access policy's to answer, where there is a {@code guard}: whether
     * the call's user may {@code action} it — {@link AccessAction#USE} to search, {@link AccessAction#WRITE}
     * to add or remove. A call outside any chat has no user to ask about.
     *
     * @param guard the installation's access guard; {@code null} for none
     */
    static String refusedStore(VectorStoreService service, String storeName, ToolCallScope callScope,
                               AccessGuard guard, AccessAction action) {
        VectorStoreCaller caller = caller(callScope);
        if (!service.isReachable(storeName, caller)) {
            return "Error: store '" + storeName + "' holds another chat's uploads and is not accessible "
                    + "here. Omit 'store' to search the files attached to this chat.";
        }
        if (guard == null || caller.user().isEmpty() || !service.isReachable(storeName, VectorStoreCaller.none())
                || guard.allows(caller.user().get(), action, service.resourceOf(storeName))) {
            return null;
        }
        return "Error: you may not " + action.name().toLowerCase(Locale.ROOT) + " store '" + storeName + "'.";
    }

    /** The scope a new store is tied to; empty when the call has no chat or agent the scope asks for. */
    private static Optional<StoreScope> scope(String scope, ToolCallScope callScope) {
        return switch (scope == null ? "global" : scope) {
            case "session" -> callScope.sessionId().map(StoreScope::session);
            case "agent" -> callScope.agentId().map(StoreScope::agent);
            default -> Optional.of(StoreScope.GLOBAL);
        };
    }

    /** From a tool argument: an object with {@code id} and optionally the rest, or a bare id. */
    private static EntitySelector selector(Object raw) {
        if (!(raw instanceof Map<?, ?> map)) {
            return EntitySelector.of(String.valueOf(raw));
        }
        EntitySelector selector = EntitySelector.of(String.valueOf(map.get("id")));
        if (map.get("type") instanceof String type && !type.isBlank()) {
            selector = selector.withType(EntityType.fromWire(type));
        }
        if (map.get("source") instanceof String source && !source.isBlank()) {
            selector = selector.withSource(source);
        }
        if (map.get("container") instanceof String container && !container.isBlank()) {
            selector = selector.withContainer(container);
        }
        return selector;
    }

    private static Map<String, Object> schema(Map<String, Object> properties, List<String> required) {
        Map<String, Object> schema = new LinkedHashMap<>();
        schema.put("type", "object");
        schema.put("properties", properties);
        schema.put("required", required);
        return schema;
    }

    private static String str(Map<String, Object> arguments, String key) {
        return arguments.get(key) instanceof String s && !s.isBlank() ? s : null;
    }

    private static int clamp(Object raw, int fallback, int max) {
        try {
            int value = raw == null ? fallback : Integer.parseInt(String.valueOf(raw));
            return Math.max(1, Math.min(value, max));
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private static String truncate(String text) {
        String stripped = text.strip();
        return stripped.length() > 1500 ? stripped.substring(0, 1500) + "…" : stripped;
    }
}
