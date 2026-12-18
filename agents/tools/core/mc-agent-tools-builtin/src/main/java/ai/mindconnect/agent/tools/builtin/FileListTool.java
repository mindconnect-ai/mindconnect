package ai.mindconnect.agent.tools.builtin;

import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.ToolOutput;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.tool.domain.FileRoots;
import ai.mindconnect.agent.tool.domain.WorkspaceEntry;
import ai.mindconnect.agent.tool.port.out.WorkspaceFiles;
import ai.mindconnect.agent.tool.service.LocalWorkspaceFiles;

import ai.mindconnect.common.TestOnly;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

public class FileListTool implements Tool {
    public static final String NAME = "file_list";


    private final Path baseDir;
    private final FileRoots roots;
    private final WorkspaceFiles files;

    @TestOnly
    public FileListTool(Path baseDir) {
        this(FileRoots.basedOn(baseDir));
    }

    /** Rooted at the session's directories — the base for relative paths, the rest by absolute path. */
    @TestOnly
    public FileListTool(FileRoots roots) {
        this(new LocalWorkspaceFiles(roots));
    }

    /** Working on {@code files}: this machine's, or a workspace that lives elsewhere. */
    public FileListTool(WorkspaceFiles files) {
        this.files = files;
        this.roots = files.roots();
        this.baseDir = roots.base();
    }

    @Override
    public ToolDefinition definition() {
        return new ToolDefinition(NAME, "Lists files and directories under a given path (relative to the base directory). " +
                "Use '.' or empty string for the base directory itself.", Map.of(
                "type", "object",
                "properties", Map.of(
                        "path", Map.of(
                                "type", "string",
                                "description", "Relative path within the base directory to list"
                        )
                ),
                "required", new String[0]
        ));
    }

    @Override
    public ToolOutput execute(ToolCall call) {
        return ToolOutput.ok(execute(call.arguments()));
    }

    public String execute(Map<String, Object> arguments) {
        String raw = ToolPaths.firstString(arguments, ToolPaths.PATH_ALIASES);
        if (raw == null) raw = ".";
        String relative = ToolPaths.normalise(raw, baseDir);
        if (relative.isBlank()) relative = ".";

        Path target = roots.resolve(relative).orElse(null);
        if (target == null) {
            return roots.outsideError(raw);
        }
        Optional<WorkspaceEntry> targetEntry;
        try {
            targetEntry = files.stat(target);
        } catch (IOException e) {
            return WorkspaceFiles.couldNotCheck(relative, e);
        }
        if (targetEntry.isEmpty()) {
            return "Error: path does not exist: " + relative;
        }
        if (!targetEntry.get().directory()) {
            return "Error: path is not a directory: " + relative;
        }

        try {
            String listing = files.list(target).stream()
                    .sorted(Comparator.comparing(WorkspaceEntry::path))
                    .map(entry -> entry.directory() ? entry.name() + "/" : entry.name())
                    .collect(Collectors.joining("\n"));
            String header = "Directory: " + target.toAbsolutePath();
            return listing.isEmpty() ? header + "\n(empty directory)" : header + "\n" + listing;
        } catch (IOException e) {
            return "Error listing directory: " + e.getMessage();
        }
    }
}
