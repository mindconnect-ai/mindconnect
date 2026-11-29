package ai.mindconnect.vectorstore.tools;

import ai.mindconnect.agent.tool.port.out.ChainedDocumentTextReader;
import ai.mindconnect.agent.tool.port.out.DocumentTextReader;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.ServiceLoader;

/**
 * A file read into the text a vector store ingests, the one way {@code vector_ingest_file} and the
 * REST API's upload do it: through a {@link DocumentTextReader}, told the file's probed media type
 * and its name. {@link #chained} is the chain both use, so a document type reads the same in either;
 * the document module joins it through the {@link ServiceLoader} wherever it is on the class path,
 * and neither user depends on it.
 */
public final class FileTextReader {

    private final DocumentTextReader reader;

    public FileTextReader(DocumentTextReader reader) {
        this.reader = reader;
    }

    /** Plain UTF-8 text for every file: what a host without readers gets. */
    public static FileTextReader plainText() {
        return new FileTextReader(new PlainTextFileReader());
    }

    /**
     * The host's reader, if it has one, then the readers registered on the class path (with
     * {@code mc-agent-tools-document}, Tika's for documents), and plain text last.
     */
    public static FileTextReader chained(Optional<DocumentTextReader> hostReader) {
        List<DocumentTextReader> chain = new ArrayList<>();
        hostReader.ifPresent(chain::add);
        ServiceLoader.load(DocumentTextReader.class).forEach(chain::add);
        chain.add(new PlainTextFileReader());
        return new FileTextReader(new ChainedDocumentTextReader(chain));
    }

    /** The file's text as the reader gives it; empty for a file the reader finds unreadable. */
    public String read(Path file) throws IOException {
        String contentType = Files.probeContentType(file);
        try (InputStream body = Files.newInputStream(file)) {
            return reader.read(file.toUri().toString(), contentType == null ? "" : contentType, body).orElse("");
        }
    }
}
