package ai.mindconnect.agent.tools.document;

import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.ToolOutput;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.tool.domain.FileRoots;
import ai.mindconnect.agent.tool.port.out.WorkspaceFiles;
import ai.mindconnect.common.TestOnly;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.agent.tool.service.LocalWorkspaceFiles;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

/**
 * Returns a document's structure as data: one entry per heading with its exact
 * content — the deterministic counterpart to asking an LLM to split a document.
 * Output is strict JSON, so workflows can {@code JSON.parse} it directly.
 */
public final class DocumentSectionsTool implements Tool {
    public static final String NAME = "document_sections";


    private static final Logger log = LoggerFactory.getLogger(DocumentSectionsTool.class);

    private final Path baseDir;
    private final FileRoots roots;
    private final WorkspaceFiles files;
    private final DocumentReader reader;
    private final ObjectMapper json;

    @TestOnly
    public DocumentSectionsTool(Path baseDir, DocumentReader reader, JsonMapperFactory json) {
        this(FileRoots.basedOn(baseDir), reader, json);
    }

    /** Rooted at the session's directories — the base for relative paths, the rest by absolute path. */
    @TestOnly
    public DocumentSectionsTool(FileRoots roots, DocumentReader reader, JsonMapperFactory json) {
        this(new LocalWorkspaceFiles(roots), reader, json);
    }

    /** Working on {@code files}: this machine's, or a workspace that lives elsewhere. */
    public DocumentSectionsTool(WorkspaceFiles files, DocumentReader reader, JsonMapperFactory json) {
        this.files = files;
        this.roots = files.roots();
        this.baseDir = roots.base();
        this.reader = reader;
        this.json = json.create();
    }

    @Override
    public ToolDefinition definition() {
        return new ToolDefinition(NAME, "Opens a file on the filesystem. A file the user attached to this chat is one too when the prompt names a path for it — pass that path; without a path it is not on the filesystem and vector_search is the way to it. " +
               "Splits a document (PDF, Word .docx, text/markdown) into its sections — one per " +
               "heading, each with its exact content — and returns them as a JSON array: " +
               "{\"path\", \"sectionCount\", \"sections\": [{\"index\", \"level\", \"title\", \"content\"}]}. " +
               "Word boundaries are exact (heading styles); PDFs are page-granular (bookmarks). " +
               "With include_content=false only the structure is returned (like document_outline, " +
               "but as data). Note: with content included the result can be large — for a quick " +
               "overview prefer include_content=false or document_outline.", Map.of(
                "type", "object",
                "properties", Map.of(
                        "path", Map.of(
                                "type", "string",
                                "description", "Path to the document, relative to the base directory."
                        ),
                        "include_content", Map.of(
                                "type", "boolean",
                                "description", "Include each section's content (default true); false returns only index/level/title."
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
        boolean includeContent = !(arguments.get("include_content") instanceof Boolean b) || b;

        String relative = rawPath.toString();
        Path target = roots.resolve(relative).orElse(null);
        if (target == null) {
            return roots.outsideError(relative);
        }
        String fileError = DocumentFiles.fileError(files, target, relative);
        if (fileError != null) {
            return fileError;
        }

        try {
            DocumentModel model = reader.load(files, baseDir, target);
            ObjectNode root = this.json.createObjectNode();
            root.put("path", model.relativePath());
            root.put("sectionCount", model.sections().size());
            ArrayNode sections = root.putArray("sections");
            for (DocumentModel.Section section : model.sections()) {
                ObjectNode node = sections.addObject();
                node.put("index", section.index());
                node.put("level", section.level());
                node.put("title", section.title());
                if (includeContent) {
                    node.put("content", section.content());
                }
            }
            return this.json.writeValueAsString(root);
        } catch (Exception e) {
            log.warn("document_sections: failed to parse {}: {}", relative, e.getMessage());
            return "Error: could not parse document: " + e.getMessage();
        }
    }
}
