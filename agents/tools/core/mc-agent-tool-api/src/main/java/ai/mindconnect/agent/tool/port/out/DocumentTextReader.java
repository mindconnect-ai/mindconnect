package ai.mindconnect.agent.tool.port.out;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.Optional;

/**
 * Turns content fetched from somewhere — an HTML page, a PDF, a Word file — into Markdown, for a
 * tool that fetched it, as {@code web_read} does with every page it reads. A reader says which
 * content types it {@linkplain #canRead serves}; whoever holds several asks the first that serves
 * the type. Shortening the text to what a caller asked for is the caller's business, not the
 * reader's, so it applies to every type alike.
 *
 * <p>A tool takes readers from its {@link ToolEnvironment} and from the
 * {@link java.util.ServiceLoader}: a module that reads documents registers its reader, so the
 * tool reads those documents exactly where that module is on the classpath and never depends
 * on it.
 */
public interface DocumentTextReader {

    /**
     * Whether this reader turns content of {@code contentType} into text — a media type as an HTTP
     * response names it, parameters such as {@code charset} included; empty when none was named.
     */
    boolean canRead(String contentType);

    /**
     * The content {@code body}, which came from {@code url} as {@code contentType}, as Markdown;
     * empty when it turns out unreadable after all.
     */
    Optional<String> read(String url, String contentType, InputStream body) throws IOException;

    /**
     * Several readers as one: content goes to the first that {@linkplain #canRead reads} its type.
     * A tool puts the reader of its environment and the ones the {@link java.util.ServiceLoader}
     * finds first and its own fallback last, so a reader serves exactly the types it claims.
     */
    static DocumentTextReader combined(List<DocumentTextReader> readers) {
        return new ChainedDocumentTextReader(readers);
    }
}
