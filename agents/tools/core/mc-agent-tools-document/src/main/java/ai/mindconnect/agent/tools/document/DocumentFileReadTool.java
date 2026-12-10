package ai.mindconnect.agent.tools.document;

import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.ToolOutput;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.tool.domain.FileRoots;
import ai.mindconnect.agent.tool.port.out.WorkspaceFiles;
import ai.mindconnect.agent.tool.service.LocalWorkspaceFiles;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

/**
 * Reads any file — plain text, PDF, Word, HTML, etc. — by delegating to
 * {@link DocumentParser} for format detection and extraction.
 * Prefer the lightweight {@code file_read} tool for plain text files.
 */
public class DocumentFileReadTool implements Tool {
    public static final String NAME = "document_file_read";


    private final Path baseDir;
    private final FileRoots roots;
    private final WorkspaceFiles files;

    public DocumentFileReadTool(Path baseDir) {
        this(FileRoots.basedOn(baseDir));
    }

    /** Rooted at the session's directories — the base for relative paths, the rest by absolute path. */
    public DocumentFileReadTool(FileRoots roots) {
        this(new LocalWorkspaceFiles(roots));
    }

    /** Working on {@code files}: this machine's, or a workspace that lives elsewhere. */
    public DocumentFileReadTool(WorkspaceFiles files) {
        this.files = files;
        this.roots = files.roots();
        this.baseDir = roots.base();
    }

    @Override
    public ToolDefinition definition() {
        return new ToolDefinition(NAME, "Reads the contents of a file at the given path (relative to the base directory). " +
               "Supports plain text, PDF, Word, HTML, and other document formats via Apache Tika. " +
               "For large multi-page documents prefer document_outline + read_document for targeted access. " +
               "A file the user attached to this chat is on the filesystem too when the prompt names " +
               "a path for it — pass that path; without a path use vector_search for it.", Map.of(
                "type", "object",
                "properties", Map.of(
                        "path", Map.of(
                                "type", "string",
                                "description", "Relative path to the file within the base directory"
                        )
                ),
                "required", new String[]{"path"}
        ));
    }

    @Override
    public ToolOutput execute(ToolCall call) {
        return ToolOutput.ok(execute(call.arguments()));
    }

    public String execute(Map<String, Object> arguments) {
        String relative = (String) arguments.get("path");
        if (relative == null || relative.isBlank()) {
            return "Error: path is required";
        }
        Path target = roots.resolve(relative).orElse(null);
        if (target == null) {
            return roots.outsideError(relative);
        }
        java.util.Optional<ai.mindconnect.agent.tool.domain.WorkspaceEntry> entry;
        try {
            entry = files.stat(target);
        } catch (java.io.IOException e) {
            return WorkspaceFiles.couldNotCheck(relative, e);
        }
        if (entry.isEmpty()) {
            return "Error: file does not exist: " + relative;
        }
        if (entry.get().directory()) {
            return "Error: path is a directory, use file_list instead";
        }
        try {
            try (WorkspaceFiles.LocalFile local = files.localFile(target)) {
                return DocumentParser.parseFile(local.path());
            }
        } catch (Exception e) {
            return "Error reading file: " + e.getMessage();
        }
    }
}
