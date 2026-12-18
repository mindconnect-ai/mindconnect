package ai.mindconnect.agent.tools.document;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Optional;

import ai.mindconnect.agent.tool.domain.WorkspaceEntry;
import ai.mindconnect.agent.tool.port.out.WorkspaceFiles;

final class DocumentFiles {

    private DocumentFiles() {}

    /**
     * Why {@code target} cannot be read as a document — missing, or no regular
     * file — or {@code null} when it can. When the workspace does not answer
     * (a remote one refusing or timing out) it says so rather than "does not
     * exist", which would send the model off to write the file anew.
     */
    static String fileError(WorkspaceFiles files, Path target, String relative) {
        Optional<WorkspaceEntry> entry;
        try {
            entry = files.stat(target);
        } catch (IOException e) {
            return WorkspaceFiles.couldNotCheck(relative, e);
        }
        if (entry.isEmpty()) return "Error: file does not exist: " + relative;
        if (!entry.get().regularFile()) return "Error: not a regular file: " + relative;
        return null;
    }
}
