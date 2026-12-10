package ai.mindconnect.agent.tools.builtin;

import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.ToolOutput;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.tool.domain.FileRoots;
import ai.mindconnect.agent.tool.port.out.WorkspaceFiles;
import ai.mindconnect.agent.tool.service.LocalWorkspaceFiles;

import ai.mindconnect.common.TestOnly;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Map;

public class FileWriteTool implements Tool {
    public static final String NAME = "file_write";


    private final Path baseDir;
    private final FileRoots roots;
    private final WorkspaceFiles files;

    @TestOnly
    public FileWriteTool(Path baseDir) {
        this(FileRoots.basedOn(baseDir));
    }

    /** Rooted at the session's directories — the base for relative paths, the rest by absolute path. */
    @TestOnly
    public FileWriteTool(FileRoots roots) {
        this(new LocalWorkspaceFiles(roots));
    }

    /** Working on {@code files}: this machine's, or a workspace that lives elsewhere. */
    public FileWriteTool(WorkspaceFiles files) {
        this.files = files;
        this.roots = files.roots();
        this.baseDir = roots.base();
    }

    /** Writes a file. */
    @Override
    public boolean needsApproval() {
        return true;
    }

    @Override
    public ToolDefinition definition() {
        return new ToolDefinition(NAME, "Writes content to a file at the given path (relative to the base directory). Creates parent directories if needed.", Map.of(
                "type", "object",
                "properties", Map.of(
                        "path", Map.of(
                                "type", "string",
                                "description", "Relative path to the file within the base directory"
                        ),
                        "content", Map.of(
                                "type", "string",
                                "description", "Content to write to the file"
                        )
                ),
                "required", new String[]{"path", "content"}
        ));
    }

    @Override
    public ToolOutput execute(ToolCall call) {
        return ToolOutput.ok(execute(call.arguments()));
    }

    public String execute(Map<String, Object> arguments) {
        String raw = ToolPaths.firstString(arguments, ToolPaths.PATH_ALIASES);
        if (raw == null) {
            return ToolPaths.missingArgError("path", ToolPaths.PATH_ALIASES, arguments);
        }
        String content = ToolPaths.firstString(arguments, ToolPaths.CONTENT_ALIASES);
        if (content == null) {
            // Empty file is a legitimate use case — accept "" but not missing.
            Object exact = arguments.get("content");
            if (exact != null) content = exact.toString();
            else return ToolPaths.missingArgError("content", ToolPaths.CONTENT_ALIASES, arguments);
        }

        String relative = ToolPaths.normalise(raw, baseDir);
        Path target = roots.resolve(relative).orElse(null);
        if (target == null) {
            return roots.outsideError(raw);
        }

        try {
            files.write(target, content.getBytes(StandardCharsets.UTF_8));
            return "Written " + content.length() + " chars to " + target.toAbsolutePath();
        } catch (IOException e) {
            return "Error writing file: " + e.getMessage();
        }
    }
}
