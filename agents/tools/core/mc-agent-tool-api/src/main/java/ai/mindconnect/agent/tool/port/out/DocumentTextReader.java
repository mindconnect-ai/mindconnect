package ai.mindconnect.agent.tool.port.out;

import java.io.IOException;
import java.io.InputStream;
import java.util.Optional;

/**
 * Turns a document — a PDF, a Word file, a spreadsheet — into text, for a tool that fetched one
 * and does not parse such formats itself, as {@code web_read} does with everything that is not
 * HTML. A tool asks its {@link ToolEnvironment} for one and, where the host put none there, the
 * {@link java.util.ServiceLoader}: the module that reads documents registers its reader, so the
 * tool reads documents exactly where that module is on the classpath and never depends on it.
 */
public interface DocumentTextReader {

    /**
     * The text of the document {@code body}, which came from {@code url} as {@code contentType};
     * empty when this reader cannot read documents of that type.
     */
    Optional<String> read(String url, String contentType, InputStream body) throws IOException;
}
