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
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Reads a text file the way {@code cat -n} shows it: every line numbered,
 * so a line the model wants to edit or cite has a number to name. A file
 * longer than one call may carry is read in pages — {@code offset} names
 * the first line, {@code limit} how many — and the tool says where to
 * continue. A binary file is refused with a pointer to the document tools.
 */
public class FileReadTool implements Tool {
    public static final String NAME = "file_read";


    /** The most one call returns — a page, not the file. */
    static final int MAX_CHARS = 20_000;
    /** How many lines a call reads when the caller names no limit. */
    static final int DEFAULT_LIMIT = 2_000;
    /** A single line longer than this is cut, with a marker; a minified bundle is not worth the context. */
    static final int MAX_LINE_CHARS = 2_000;

    private final Path baseDir;
    private final FileRoots roots;
    private final WorkspaceFiles files;

    @TestOnly
    public FileReadTool(Path baseDir) {
        this(FileRoots.basedOn(baseDir));
    }

    /** Rooted at the session's directories — the base for relative paths, the rest by absolute path. */
    @TestOnly
    public FileReadTool(FileRoots roots) {
        this(new LocalWorkspaceFiles(roots));
    }

    /** Working on {@code files}: this machine's, or a workspace that lives elsewhere. */
    public FileReadTool(WorkspaceFiles files) {
        this.files = files;
        this.roots = files.roots();
        this.baseDir = roots.base();
    }

    @Override
    public ToolDefinition definition() {
        return new ToolDefinition(NAME, "Reads a text file and returns its lines numbered, `cat -n` style. Reads up to " + DEFAULT_LIMIT
                + " lines (at most " + MAX_CHARS + " characters) per call; for a longer file pass `offset` "
                + "(the first line to read, 1-based) and `limit`, and the result says where to continue. "
                + "Paths are relative to the working directory " + baseDir + " or absolute into one of the "
                + "session's directories. Binary files — PDF, Word, images — are refused: use "
                + "document_file_read or the document tools for those. A file the user attached to this "
                + "chat is on disk when the system prompt names its path; without a path it has none — use "
                + "vector_search for it.", Map.of(
                "type", "object",
                "properties", Map.of(
                        "path", Map.of(
                                "type", "string",
                                "description", "Path of the file, relative to the working directory or absolute"
                        ),
                        "offset", Map.of(
                                "type", "integer",
                                "description", "The first line to read, 1-based. Default 1."
                        ),
                        "limit", Map.of(
                                "type", "integer",
                                "description", "How many lines to read from `offset`. Default " + DEFAULT_LIMIT + "."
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
        String raw = ToolPaths.firstString(arguments, ToolPaths.PATH_ALIASES);
        if (raw == null) {
            return ToolPaths.missingArgError("path", ToolPaths.PATH_ALIASES, arguments);
        }
        String relative = ToolPaths.normalise(raw, baseDir);
        Path target = roots.resolve(relative).orElse(null);
        if (target == null) {
            return roots.outsideError(raw);
        }
        Optional<WorkspaceEntry> entry;
        try {
            entry = files.stat(target);
        } catch (IOException e) {
            return WorkspaceFiles.couldNotCheck(relative, e);
        }
        if (entry.isEmpty()) {
            return "Error: file does not exist: " + relative;
        }
        if (entry.get().directory()) {
            return "Error: path is a directory, use file_list instead";
        }
        int offset = Math.max(1, intArg(arguments.get("offset"), 1));
        int limit = intArg(arguments.get("limit"), DEFAULT_LIMIT);
        if (limit <= 0) limit = DEFAULT_LIMIT;

        if (FileWalks.isBinary(files, target)) {
            return "Error: " + relative + " is a binary file. For a PDF, Word or other document use "
                    + "document_file_read or read_document; an image goes to the model as an attachment.";
        }
        List<String> lines;
        try {
            // UTF-8 when the bytes are UTF-8, ISO-8859-1 otherwise: a legacy file reads with its umlauts.
            lines = FileWalks.readText(files, target).text().lines().toList();
        } catch (IOException e) {
            return "Error reading file: " + e.getMessage();
        }
        return render(relative, lines, offset, limit);
    }

    /** The page: numbered lines from {@code offset}, cut at {@code limit} lines or {@link #MAX_CHARS}, with a pointer onward. */
    static String render(String shownPath, List<String> lines, int offset, int limit) {
        int total = lines.size();
        if (total == 0) {
            return "(empty file)";
        }
        if (offset > total) {
            return "Error: offset " + offset + " is past the end — the file has " + total + " lines.";
        }
        int width = String.valueOf(Math.min(total, offset + limit - 1)).length();
        StringBuilder out = new StringBuilder();
        int line = offset;
        int shown = 0;
        boolean cutByChars = false;
        while (line <= total && shown < limit) {
            String text = lines.get(line - 1);
            if (text.length() > MAX_LINE_CHARS) {
                text = text.substring(0, MAX_LINE_CHARS) + " …[line cut after " + MAX_LINE_CHARS + " chars]";
            }
            String numbered = String.format("%" + width + "d\t%s%n", line, text);
            if (out.length() + numbered.length() > MAX_CHARS && shown > 0) {
                cutByChars = true;
                break;
            }
            out.append(numbered);
            line++;
            shown++;
        }
        int last = offset + shown - 1;
        if (last < total) {
            out.append("\n[lines ").append(offset).append('-').append(last).append(" of ").append(total);
            if (cutByChars) {
                out.append(", cut at ").append(MAX_CHARS).append(" chars");
            }
            out.append(" — continue with offset=").append(last + 1).append(']');
        } else if (offset > 1) {
            out.append("\n[lines ").append(offset).append('-').append(last).append(" of ").append(total)
                    .append(" — end of file]");
        }
        return out.toString().stripTrailing();
    }

    private static int intArg(Object raw, int fallback) {
        if (raw == null) return fallback;
        try {
            return raw instanceof Number n ? n.intValue() : Integer.parseInt(raw.toString().trim());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }
}
