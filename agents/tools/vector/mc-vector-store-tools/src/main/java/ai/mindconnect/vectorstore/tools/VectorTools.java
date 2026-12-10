package ai.mindconnect.vectorstore.tools;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import ai.mindconnect.agent.AgentId;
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
import ai.mindconnect.agent.tool.port.out.ToolEnvironment;
import ai.mindconnect.agent.tool.port.out.ToolFactory;
import ai.mindconnect.vectorstore.embedding.EmbeddingIndex.EmbeddingHit;
import ai.mindconnect.vectorstore.embedding.EntityRef;
import ai.mindconnect.vectorstore.embedding.EntityType;
import ai.mindconnect.vectorstore.embedding.MetadataFilter;

/**
 * The three knowledge tools over {@link VectorStores}. All of them take a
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

    /** The name prefix of a chat's upload store: {@code session-<sessionId>}. */
    public static final String SESSION_STORE_PREFIX = ChatStorePolicy.CHAT_STORE_PREFIX;

    private VectorTools() {}

    /** Shared bind/availability logic for the three factories. */
    abstract static class BaseFactory implements ToolFactory {
        // Set by bind() — on the thread that warms the tools up — and read on any other: volatile.
        protected volatile VectorStores stores;
        /** What the environment lacked at the bind; said by the registry once an agent names the tool. */
        private volatile String lacking = "not bound yet";

        /** Where the installation's access guard is looked up, at each tool made; none until the bind. */
        private volatile ToolEnvironment environment;

        @Override public String group() { return "knowledge"; }

        /** One look at the environment: what it lacks, and the stores only where it lacks nothing. */
        @Override public void bind(ToolEnvironment env) {
            this.lacking = DefaultVectorStores.lacking(env).orElse(null);
            this.stores = lacking == null ? VectorStores.fromEnvironment(env).orElse(null) : null;
            this.environment = env;
        }

        /** The installation's access guard; {@code null} where there is none, and nothing beyond the chat rule is asked. */
        protected AccessGuard guard() {
            ToolEnvironment env = environment;
            return env == null ? null : env.get(AccessGuard.class).orElse(null);
        }

        @Override public boolean isAvailable() { return stores != null; }

        @Override public String unavailableBecause() {
            return lacking != null ? lacking : ToolFactory.super.unavailableBecause();
        }
    }

    public static final class UpsertFactory extends BaseFactory {
        @Override public String name() { return UpsertTool.NAME; }
        @Override public Tool create(ToolBinding binding, Optional<ToolCallScope> caller) {
            return new UpsertTool(stores, caller.orElse(null), guard());
        }
    }

    public static final class SearchFactory extends BaseFactory {
        @Override public String name() { return SearchTool.NAME; }
        @Override public Tool create(ToolBinding binding, Optional<ToolCallScope> caller) {
            return new SearchTool(stores, caller.orElse(null), guard());
        }
    }

    public static final class DeleteFileFactory extends BaseFactory {
        @Override public String name() { return DeleteFileTool.NAME; }
        @Override public Tool create(ToolBinding binding, Optional<ToolCallScope> caller) {
            return new DeleteFileTool(stores, caller.orElse(null), guard());
        }
    }

    record UpsertTool(VectorStores stores, ToolCallScope callScope, AccessGuard guard) implements Tool {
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
            String denied = refusedStore(stores, storeName, callScope, guard, AccessAction.WRITE);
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
                List<VectorStore.TextChunk> chunks = new ArrayList<>(texts.size());
                for (int i = 0; i < texts.size(); i++) {
                    Map<String, String> metadata = titles.get(i).isBlank()
                            ? Map.of("file", name)
                            : Map.of("file", name, "title", titles.get(i));
                    chunks.add(VectorStore.TextChunk.of(texts.get(i)).withMetadata(metadata));
                }
                String scopeArg = str(arguments, "scope");
                VectorStoreInstance.Scope scope = switch (scopeArg == null ? "global" : scopeArg) {
                    case "session" -> VectorStoreInstance.Scope.SESSION;
                    case "agent" -> VectorStoreInstance.Scope.AGENT;
                    default -> VectorStoreInstance.Scope.GLOBAL;
                };
                String scopeRef = switch (scope) {
                    case SESSION -> callScope == null ? null
                            : callScope.sessionId().map(SessionId::value).orElse(null);
                    case AGENT -> callScope == null ? null : callScope.agentId().map(AgentId::value).orElse(null);
                    case GLOBAL -> null;
                };
                // The chat's own upload store is registered as the chat's whatever
                // scope was asked for — otherwise its owner is never recorded.
                SessionId ownChat = ownChatStore(storeName, callScope);
                if (ownChat != null) {
                    scope = VectorStoreInstance.Scope.SESSION;
                    scopeRef = ownChat.value();
                }
                // A session-scoped store is the chat's user's, like an upload store.
                String owner = scope == VectorStoreInstance.Scope.SESSION && callScope != null
                        ? callScope.userId().map(UserId::value).orElse(null) : null;
                VectorStore store = stores.open(storeName, str(arguments, "template"), scope, scopeRef, owner);
                EntityRef ref = "file".equals(str(arguments, "type"))
                        ? EntityRef.of(EntityType.FILE, EntityRef.FILE_STORE, fileId)
                        : store.documentRef(fileId);
                // A stored file is one entry, shared by every store and chat that
                // lists it, and its text is the file's: once indexed, a call only
                // lists it here — it never replaces what the others find.
                if (ref.type().equals(EntityType.FILE) && store.indexed(ref)) {
                    store.add(ref);
                    return "File '" + fileId + "' is already indexed — listed in store '" + storeName
                            + "'; its indexed text stays as it is, the chunks given were not stored.";
                }
                String storeOwner = store.settings().owner();
                long stored = store.put(ref, storeOwner == null ? null : UserId.of(storeOwner), version(chunks), chunks);
                return "Stored " + stored + " chunk(s) for file '" + fileId + "' in store '" + storeName + "'.";
            } catch (RuntimeException e) {
                return "Error: vector_upsert failed: " + e.getMessage();
            }
        }
    }

    record SearchTool(VectorStores stores, ToolCallScope callScope, AccessGuard guard) implements Tool {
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
                SessionId chat = chatSession(callScope);
                if (chat == null) {
                    return "Error: no 'store' given and no chat session to default to.";
                }
                storeName = sessionStoreName(chat);
            }
            String denied = refusedStore(stores, storeName, callScope, guard, AccessAction.USE);
            if (denied != null) {
                return denied;
            }
            int topK = clamp(arguments.get("top_k"), 5, 20);
            try {
                VectorStore store = stores.store(storeName);
                Set<EntityRef> within = null;
                if (arguments.get("entities") instanceof List<?> entities && !entities.isEmpty()) {
                    within = store.select(entities.stream().map(EntitySelector::of).toList());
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

    record DeleteFileTool(VectorStores stores, ToolCallScope callScope, AccessGuard guard) implements Tool {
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
            String denied = refusedStore(stores, storeName, callScope, guard, AccessAction.WRITE);
            if (denied != null) {
                return denied;
            }
            try {
                VectorStore store = stores.store(storeName);
                int removed = 0;
                for (EntityRef member : store.members()) {
                    if (member.id().equals(fileId)) {
                        store.remove(member);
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

    /** The upload store of a chat session — where attached files land. */
    public static String sessionStoreName(SessionId sessionId) {
        return SESSION_STORE_PREFIX + sessionId.value();
    }

    /** The chat a call belongs to: the top of its sub-agent chain, where the user's uploads are. */
    static SessionId chatSession(ToolCallScope scope) {
        if (scope == null) {
            return null;
        }
        return scope.rootSessionId().or(scope::sessionId).orElse(null);
    }

    /**
     * {@link ChatStorePolicy} for a tool call: the call's user counts only inside a chat, and the
     * chat is the call's session or the top of its sub-agent chain. A call outside any chat
     * reaches no chat's store: such runs act as a fixed {@code workflow} user, a name a real
     * account may have. A knowledge base is then the installation's access policy's to answer,
     * where there is a {@code guard}: whether the call's user may {@code action} it —
     * {@link AccessAction#USE} to search, {@link AccessAction#WRITE} to add or remove.
     *
     * @param guard the installation's access guard; {@code null} for none
     * @return the tool's error text, or {@code null} when access is fine
     */
    static String refusedStore(VectorStores stores, String storeName, ToolCallScope callScope, AccessGuard guard,
                               AccessAction action) {
        VectorStoreInstance registered = stores.registry().instance(storeName).orElse(null);
        UserId user = callScope == null || callScope.sessionId().isEmpty() ? null : callScope.userId().orElse(null);
        if (!ChatStorePolicy.reachable(storeName, registered, user, session -> inChat(session, callScope))) {
            return refusal(storeName);
        }
        if (guard == null || user == null || ChatStorePolicy.isChatStore(storeName, registered)
                || guard.allows(user, action, ChatStorePolicy.resource(storeName, registered))) {
            return null;
        }
        return "Error: you may not " + action.name().toLowerCase(java.util.Locale.ROOT) + " store '" + storeName + "'.";
    }

    /** The chat whose own upload store {@code storeName} is — the call's session or its root — or null. */
    static SessionId ownChatStore(String storeName, ToolCallScope scope) {
        return ChatStorePolicy.nameSession(storeName)
                .filter(session -> inChat(session, scope))
                .map(SessionId::of)
                .orElse(null);
    }

    /** Whether the call runs in the chat with this session id, or in a sub-agent of it. */
    private static boolean inChat(String session, ToolCallScope scope) {
        if (scope == null) {
            return false;
        }
        return scope.sessionId().map(SessionId::value).filter(session::equals).isPresent()
                || scope.rootSessionId().map(SessionId::value).filter(session::equals).isPresent();
    }

    private static String refusal(String storeName) {
        return "Error: store '" + storeName + "' holds another chat's uploads and is not accessible "
                + "here. Omit 'store' to search the files attached to this chat.";
    }

    /** What changes when the text does — the same chunks upserted again are not embedded again. */
    public static String version(List<VectorStore.TextChunk> chunks) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            for (VectorStore.TextChunk chunk : chunks) {
                digest.update(chunk.text().getBytes(StandardCharsets.UTF_8));
                digest.update((byte) 0);
                digest.update(new java.util.TreeMap<>(chunk.metadata()).toString().getBytes(StandardCharsets.UTF_8));
                digest.update((byte) 0);
            }
            return HexFormat.of().formatHex(digest.digest()).substring(0, 32);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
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
