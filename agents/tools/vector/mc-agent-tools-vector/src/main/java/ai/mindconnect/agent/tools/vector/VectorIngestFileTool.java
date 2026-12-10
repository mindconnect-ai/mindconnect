package ai.mindconnect.agent.tools.vector;

import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.port.in.AccessGuard;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.ToolOutput;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.tool.domain.FileRoots;
import ai.mindconnect.agent.tool.domain.ToolCallScope;
import ai.mindconnect.agent.tool.port.out.DocumentTextReader;
import ai.mindconnect.agent.tool.port.out.ToolEnvironment;
import ai.mindconnect.vectorstore.domain.VectorStoreSpec;
import ai.mindconnect.vectorstore.port.in.VectorStore;
import ai.mindconnect.vectorstore.port.in.VectorStoreService;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * {@code vector_ingest_file}: path in, searchable store content out — the
 * one-call ingestion for workflows ({@code glob → ForEach → vector_ingest_file}).
 * Reads the file from the session's directories — relative to the working
 * directory, or absolute into an additional one, the sandbox every file tool
 * shares — extracts text through the {@link FileTextReader} it is handed
 * (Word, PDF and the other documents where {@code mc-agent-tools-document} is
 * on the classpath, plain UTF-8 for the rest), chunks with {@link DefaultChunker}
 * (800/400, counted by the runtime's {@code TokenCounter}) and embeds into the store,
 * replacing previous chunks of the same path. A chat's upload store follows
 * the same rule as for the other knowledge tools
 * ({@link VectorTools#refusedStore}).
 */
public final class VectorIngestFileTool implements Tool {
    public static final String NAME = "vector_ingest_file";


    private final VectorStoreService service;
    private final FileRoots roots;
    private final ToolCallScope callScope;
    private final FileTextReader reader;
    private final AccessGuard guard;

    /**
     * @param reader turns a file into text; see {@link FileTextReader#chained}
     * @param guard  the installation's access guard; {@code null} for none
     */
    VectorIngestFileTool(VectorStoreService service, FileRoots roots, ToolCallScope callScope, FileTextReader reader,
                         AccessGuard guard) {
        this.service = service;
        this.roots = roots;
        this.callScope = callScope;
        this.reader = reader;
        this.guard = guard;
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

    /** Changes what a vector store holds, which everyone who searches it reads. */
    @Override
    public boolean needsApproval() {
        return true;
    }

    @Override
    public ToolDefinition definition() {
        return new ToolDefinition(NAME, "Reads a file (Word, PDF, markdown, text) and ingests its content into a vector "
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
        String denied = VectorTools.refusedStore(service, storeName, callScope, guard, AccessAction.WRITE);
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
            String text = reader.read(file);
            String template = arguments.get("template") instanceof String t && !t.isBlank() ? t : null;
            VectorStore store = service.getOrCreate(storeName, VectorStoreSpec.of()
                    .withTemplate(template)
                    .withCaller(VectorTools.caller(callScope)));
            // A file on disk is no stored file: it is a document of this store, named by its
            // path, and embedded again only when its text or the chunker changed.
            return store.ingest(store.documentRef(relative), relative, text);
        } catch (Exception e) {
            return "Error: vector_ingest_file failed for '" + relative + "': " + e.getMessage();
        }
    }

    /** Factory — same availability rules as the other knowledge tools. */
    public static final class Factory extends VectorTools.BaseFactory {
        // Set by bind() — on the thread that warms the tools up — and read by create() on any other: volatile.
        private volatile String baseDir = System.getProperty("user.home");
        /** Plain text only until {@link #bind}. */
        private volatile FileTextReader reader = FileTextReader.plainText();

        @Override public String name() { return NAME; }

        /** Files are read through {@link FileTextReader#chained}, the host's reader from the environment first. */
        @Override public void bind(ToolEnvironment env) {
            super.bind(env);
            this.baseDir = env.getString(ToolEnvironment.DEFAULT_BASE_DIR).orElse(System.getProperty("user.home"));
            this.reader = FileTextReader.chained(env.get(DocumentTextReader.class));
        }

        @Override public Tool create(ToolBinding binding, Optional<ToolCallScope> caller) {
            // The session's directories are where the files are; without a session, the configured default.
            ToolCallScope scope = caller.orElse(ToolCallScope.NONE);
            return new VectorIngestFileTool(service(), scope.fileRoots(baseDir), scope, reader, guard());
        }
    }
}
