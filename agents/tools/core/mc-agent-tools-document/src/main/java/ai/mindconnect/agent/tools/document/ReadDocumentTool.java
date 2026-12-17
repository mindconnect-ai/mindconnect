package ai.mindconnect.agent.tools.document;

import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.ToolOutput;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.tool.domain.FileRoots;
import ai.mindconnect.agent.tool.port.out.WorkspaceFiles;
import ai.mindconnect.agent.tool.service.LocalWorkspaceFiles;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

/**
 * A page range of a long document, with {@code [page N]} markers so the user
 * knows where a quoted passage came from.
 */
public class ReadDocumentTool implements Tool {
    public static final String NAME = "document_read";


    private static final Logger log = LoggerFactory.getLogger(ReadDocumentTool.class);
    /** Hard cap on output length per single tool call (~25k tokens at 4 chars/token). */
    private static final int MAX_CHARS_PER_CALL = 100_000;

    private final Path baseDir;
    private final FileRoots roots;
    private final WorkspaceFiles files;
    private final DocumentReader reader;

    public ReadDocumentTool(Path baseDir, DocumentReader reader) {
        this(FileRoots.basedOn(baseDir), reader);
    }

    /** Rooted at the session's directories — the base for relative paths, the rest by absolute path. */
    public ReadDocumentTool(FileRoots roots, DocumentReader reader) {
        this(new LocalWorkspaceFiles(roots), reader);
    }

    /** Working on {@code files}: this machine's, or a workspace that lives elsewhere. */
    public ReadDocumentTool(WorkspaceFiles files, DocumentReader reader) {
        this.files = files;
        this.roots = files.roots();
        this.baseDir = roots.base();
        this.reader = reader;
    }

    @Override
    public ToolDefinition definition() {
        return new ToolDefinition(NAME, "Opens a file on the filesystem. A file the user attached to this chat is one too when the prompt names a path for it — pass that path; without a path it is not on the filesystem and vector_search is the way to it. " +
               "Reads a specific page range from a long document (PDF or Word .docx). Returns " +
               "the text with `[page N]` markers so you can cite exact pages back to the user.\n" +
               "Always use `document_outline` FIRST to see how many pages exist and where the " +
               "section you want is. Then call this with `from_page` and `to_page`; without them it reads " +
               "from the first page as far as the cap allows.\n" +
               "Output is capped at ~25k tokens per call — request a smaller range if needed.", Map.of(
                "type", "object",
                "properties", Map.of(
                        "path", Map.of(
                                "type", "string",
                                "description", "Path to the document, relative to base directory."
                        ),
                        "from_page", Map.of(
                                "type", "integer",
                                "description", "First page to include (1-based, inclusive). Default 1."
                        ),
                        "to_page", Map.of(
                                "type", "integer",
                                "description", "Last page to include (1-based, inclusive). Default the last page."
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
        Object rawPath = arguments.get("path");
        if (rawPath == null || rawPath.toString().isBlank()) {
            return "Error: path is required";
        }
        Integer from = arguments.get("from_page") == null ? Integer.valueOf(1) : parseIntArg(arguments.get("from_page"));
        Integer to = arguments.get("to_page") == null ? Integer.valueOf(Integer.MAX_VALUE)
                : parseIntArg(arguments.get("to_page"));
        if (from == null || to == null) {
            return "Error: from_page and to_page must be integers (1-based)";
        }
        if (from < 1 || to < 1 || to < from) {
            return "Error: invalid page range from_page=" + from + " to_page=" + to;
        }

        String relative = rawPath.toString();
        Path target = roots.resolve(relative).orElse(null);
        if (target == null) {
            return roots.outsideError(relative);
        }
        String fileError = DocumentFiles.fileError(files, target, relative);
        if (fileError != null) {
            return fileError;
        }

        DocumentModel model;
        try {
            model = reader.load(files, baseDir, target);
        } catch (IOException | RuntimeException e) {
            log.warn("document_read: failed to parse {}: {}", relative, e.getMessage());
            return "Error parsing document: " + e.getMessage();
        }

        int total = model.totalPages();
        if (from > total) {
            return "Error: from_page=" + from + " is beyond the last page (" + total + ")";
        }
        int effectiveTo = Math.min(to, total);

        StringBuilder sb = new StringBuilder();
        sb.append("Document: ").append(model.relativePath()).append('\n');
        sb.append("Pages ").append(from).append("-").append(effectiveTo)
          .append(" of ").append(total).append('\n');
        sb.append("--\n");

        boolean truncated = false;
        for (int i = from; i <= effectiveTo; i++) {
            String pageText = model.pages().get(i - 1).text();
            String marker = "[page " + i + "]\n";
            if (sb.length() + marker.length() + pageText.length() > MAX_CHARS_PER_CALL) {
                int remaining = Math.max(0, MAX_CHARS_PER_CALL - sb.length() - marker.length());
                sb.append(marker);
                if (remaining > 0) {
                    sb.append(pageText, 0, Math.min(remaining, pageText.length()));
                    if (remaining < pageText.length()) {
                        sb.append("\n[…page ").append(i).append(" truncated mid-page; ");
                    } else {
                        sb.append("\n[");
                    }
                } else {
                    sb.append("\n[page ").append(i).append(" omitted; ");
                }
                sb.append("output cap reached at ~").append(MAX_CHARS_PER_CALL / 4).append(" tokens. ");
                sb.append("Request a smaller page range to see the rest.]");
                truncated = true;
                break;
            }
            sb.append(marker);
            sb.append(pageText);
            if (!pageText.endsWith("\n")) sb.append('\n');
        }
        if (!truncated && arguments.get("to_page") != null && effectiveTo < to) {
            sb.append("\n[Note: requested to_page=").append(to)
              .append(" exceeds total pages; stopped at ").append(total).append("]");
        }
        return sb.toString().stripTrailing();
    }

    private static Integer parseIntArg(Object raw) {
        if (raw == null) return null;
        if (raw instanceof Number n) return n.intValue();
        try {
            return Integer.parseInt(raw.toString());
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
