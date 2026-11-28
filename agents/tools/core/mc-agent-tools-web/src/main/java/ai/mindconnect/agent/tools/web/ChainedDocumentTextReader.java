package ai.mindconnect.agent.tools.web;

import ai.mindconnect.agent.tool.port.out.DocumentTextReader;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.Optional;

/**
 * Several readers as one: content goes to the first that {@linkplain DocumentTextReader#reads
 * reads} its type. {@code web_read} puts the readers of its environment and of the
 * {@link java.util.ServiceLoader} first and the {@link HtmlTextReader} last, so a reader serves
 * exactly the types it claims — one that claimed {@code text/html} would read HTML in jsoup's
 * place; the Tika reader of {@code mc-agent-tools-document} claims only documents.
 */
public final class ChainedDocumentTextReader implements DocumentTextReader {

    private final List<DocumentTextReader> reader;

    public ChainedDocumentTextReader(List<DocumentTextReader> reader) {
        this.reader = List.copyOf(reader);
    }

    @Override
    public boolean reads(String contentType) {
        return reader.stream().anyMatch(each -> each.reads(contentType));
    }

    @Override
    public Optional<String> read(String url, String contentType, InputStream body) throws IOException {
        for (DocumentTextReader each : reader) {
            if (each.reads(contentType)) return each.read(url, contentType, body);
        }
        return Optional.empty();
    }
}
