package ai.mindconnect.agent.tool.port.out;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.Optional;

/**
 * Several readers as one: content goes to the first that {@linkplain DocumentTextReader#canRead
 * reads} its type. A tool puts the reader of its environment and the ones the
 * {@link java.util.ServiceLoader} finds first and its own fallback last — {@code web_read} its
 * HTML reader, {@code vector_ingest_file} plain text — so a reader serves exactly the types it
 * claims; the Tika reader of {@code mc-agent-tools-document} claims only documents.
 */
public final class ChainedDocumentTextReader implements DocumentTextReader {

    private final List<DocumentTextReader> reader;

    public ChainedDocumentTextReader(List<DocumentTextReader> reader) {
        this.reader = List.copyOf(reader);
    }

    @Override
    public boolean canRead(String contentType) {
        return reader.stream().anyMatch(each -> each.canRead(contentType));
    }

    @Override
    public Optional<String> read(String url, String contentType, InputStream body) throws IOException {
        for (DocumentTextReader each : reader) {
            if (each.canRead(contentType)) return each.read(url, contentType, body);
        }
        return Optional.empty();
    }
}
