package ai.mindconnect.vectorstore.tools;

import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.ToolOutput;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.tool.domain.AgentTool;
import ai.mindconnect.agent.tool.domain.FileRoots;
import ai.mindconnect.agent.tool.domain.ToolCallScope;
import ai.mindconnect.agent.tool.port.out.ToolEnvironment;

import java.util.Optional;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * {@code vector_ingest_file}: path in, searchable store content out — the
 * one-call ingestion for workflows ({@code glob → ForEach → vector_ingest_file}).
 * Reads the file from the session's directories — relative to the working
 * directory, or absolute into an additional one, the sandbox every file tool
 * shares — extracts text (via the document reader when
 * {@code mc-agent-tools-document} is on the classpath — docx/pdf/markdown —
 * else plain UTF-8), chunks OpenAI-style (800/400) and embeds into the store,
 * replacing previous chunks of the same path. A chat's upload store follows
 * the same rule as for the other knowledge tools
 * ({@link VectorTools#refusedStore}).
 */
public final class VectorIngestFileTool implements Tool {

    private final VectorStores stores;
    private final FileRoots roots;
    private final ToolCallScope callScope;

    VectorIngestFileTool(VectorStores stores, FileRoots roots, ToolCallScope callScope) {
        this.stores = stores;
        this.roots = roots;
        this.callScope = callScope;
    }

    private String name() {
        return "vector_ingest_file";
    }

    private Map<String, Object> parametersSchema() {
        Map<String, Object> schema = new LinkedHashMap<>();
        schema.put("type", "object");
        schema.put("properties", Map.of(
                "path", Map.of("type", "string", "format", "path",
                        "description", "File path relative to the working directory, or absolute into one "
                                + "of the session's directories."),
                "store", Map.of("type", "string", "description", "Vector store name."),
                "template", Map.of("type", "string", "description",
                        "Template for creating the store if it does not exist (default: 'default').")));
        schema.put("required", List.of("path", "store"));
        return schema;
    }

    @Override
    public ToolDefinition definition() {
        return new ToolDefinition(name(), "Reads a file (Word, PDF, markdown, text) and ingests its content into a vector "
                + "store: extract, chunk, embed, store — replacing previous chunks of the same "
                + "path. Use vector_search to query it afterwards.", parametersSchema());
    }

    @Override
    public ToolOutput execute(ToolCall call) {
        return ToolOutput.ok(execute(call.arguments()));
    }

    public String execute(Map<String, Object> arguments) {
        String relative = arguments.get("path") instanceof String p && !p.isBlank() ? p : null;
        String storeName = arguments.get("store") instanceof String s && !s.isBlank() ? s : null;
        if (relative == null || storeName == null) {
            return "Error: 'path' and 'store' are required.";
        }
        String denied = VectorTools.refusedStore(stores, storeName, callScope);
        if (denied != null) {
            return denied;
        }
        Path file = roots.resolve(relative).orElse(null);
        if (file == null) {
            return roots.outsideError(relative);
        }
        if (!Files.isRegularFile(file)) {
            return "Error: no such file: " + relative;
        }
        try {
            String text = extractText(file);
            String template = arguments.get("template") instanceof String t && !t.isBlank() ? t : null;
            // The chat's own upload store is registered as the chat's, owned by its user.
            SessionId ownChat = VectorTools.ownChatStore(storeName, callScope);
            var store = ownChat == null
                    ? stores.open(storeName, template, VectorStoreInstance.Scope.GLOBAL, null)
                    : stores.open(storeName, template, VectorStoreInstance.Scope.SESSION, ownChat.value(),
                            callScope.userId() == null ? null : callScope.userId().value());
            // A file on disk is no stored file: it is a document of this store, named by its
            // path, and embedded again only when its text changed.
            String owner = store.settings().owner();
            return DirectIngestion.ingest(store, store.documentRef(relative),
                    owner == null ? null : ai.mindconnect.agent.UserId.of(owner),
                    VectorTools.version(java.util.List.of(new VectorStore.TextChunk(text, java.util.Map.of()))),
                    relative, text);
        } catch (Exception e) {
            return "Error: vector_ingest_file failed for '" + relative + "': " + e.getMessage();
        }
    }

    /**
     * Document extraction when the document module is present (sections keep
     * their headings as context); plain UTF-8 otherwise. The reader names the
     * document relative to a directory: the working directory when the file
     * is in it, else the file's own directory.
     */
    private String extractText(Path file) throws Exception {
        try {
            Class.forName("ai.mindconnect.agent.tools.document.DocumentReader");
            Path base = file.startsWith(roots.base()) ? roots.base() : file.getParent();
            return DocumentExtraction.sectionsAsText(base, file);
        } catch (ClassNotFoundException e) {
            return Files.readString(file, StandardCharsets.UTF_8);
        }
    }

    /** Isolated so the optional document types link only when present. */
    private static final class DocumentExtraction {
        static String sectionsAsText(Path base, Path file) throws Exception {
            var model = new ai.mindconnect.agent.tools.document.DocumentReader()
                    .load(base, file);
            StringBuilder text = new StringBuilder();
            for (var section : model.sections()) {
                if (section.title() != null && !section.title().isBlank()) {
                    text.append(section.title()).append('\n');
                }
                text.append(section.content()).append("\n\n");
            }
            return text.toString();
        }
    }

    /** Factory — same availability rules as the other knowledge tools. */
    public static final class Factory extends VectorTools.BaseFactory {
        private String baseDir;

        @Override public String name() { return "vector_ingest_file"; }

        @Override public void bind(ToolEnvironment env) {
            super.bind(env);
            this.baseDir = env.getString("defaultBaseDir").orElse(null);
        }

        @Override public Tool create(AgentTool agentTool, Optional<ToolCallScope> caller) {
            // The session's directories are where the files are; without a session, the configured default.
            String fallback = baseDir == null || baseDir.isBlank() ? System.getProperty("user.home") : baseDir;
            FileRoots roots = caller.map(scope -> scope.fileRoots(fallback)).orElse(FileRoots.of(Path.of(fallback)));
            return new VectorIngestFileTool(stores, roots, caller.orElse(null));
        }
    }
}
