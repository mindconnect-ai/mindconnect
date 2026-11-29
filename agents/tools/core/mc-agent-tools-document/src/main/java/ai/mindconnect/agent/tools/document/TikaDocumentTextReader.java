package ai.mindconnect.agent.tools.document;

import ai.mindconnect.agent.tool.port.out.DocumentTextReader;
import org.apache.tika.Tika;
import org.apache.tika.exception.TikaException;
import org.apache.tika.metadata.Metadata;
import org.apache.tika.metadata.TikaCoreProperties;
import org.apache.tika.parser.AutoDetectParser;
import org.apache.tika.parser.ParseContext;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Documents read with Tika — PDF, Word, Excel, PowerPoint, OpenDocument, RTF and whatever else
 * its standard parsers know. Registered for the {@link java.util.ServiceLoader}, so
 * {@code web_read} reads documents wherever this module is on the classpath. It claims documents
 * only: never {@code text/*} or XHTML, which the web module's HTML reader reads — except
 * {@code text/rtf}, which is a document — and also content of no or an unspecific type
 * ({@code application/octet-stream}), which Tika tells from the bytes. The URL's file name and
 * the content type help Tika tell the format; a body Tika cannot make sense of is an empty
 * answer, not an error.
 */
public final class TikaDocumentTextReader implements DocumentTextReader {

    private static final Tika TIKA = new Tika();

    /** What Tika's parsers read, documents only: no text, no XHTML. */
    private static final Set<String> DOCUMENT_TYPE = new AutoDetectParser().getSupportedTypes(new ParseContext())
            .stream()
            .map(type -> type.getBaseType().toString())
            .filter(type -> !type.startsWith("text/") || type.equals("text/rtf"))
            .filter(type -> !type.equals("application/xhtml+xml"))
            .collect(Collectors.toUnmodifiableSet());

    @Override
    public boolean canRead(String contentType) {
        String type = contentType == null ? "" : contentType.split(";")[0].strip().toLowerCase(Locale.ROOT);
        return type.isEmpty() || type.equals("application/octet-stream") || DOCUMENT_TYPE.contains(type);
    }

    @Override
    public Optional<String> read(String url, String contentType, InputStream body) throws IOException {
        Metadata metadata = new Metadata();
        if (contentType != null && !contentType.isBlank()) metadata.set(Metadata.CONTENT_TYPE, contentType);
        fileName(url).ifPresent(name -> metadata.set(TikaCoreProperties.RESOURCE_NAME_KEY, name));
        try {
            String text = TIKA.parseToString(body, metadata);
            return text.isBlank() ? Optional.empty() : Optional.of(text);
        } catch (TikaException e) {
            return Optional.empty();
        }
    }

    private static Optional<String> fileName(String url) {
        try {
            String path = URI.create(url).getPath();
            if (path == null || path.isBlank() || path.endsWith("/")) return Optional.empty();
            return Optional.of(path.substring(path.lastIndexOf('/') + 1));
        } catch (IllegalArgumentException notAUri) {
            return Optional.empty();
        }
    }
}
