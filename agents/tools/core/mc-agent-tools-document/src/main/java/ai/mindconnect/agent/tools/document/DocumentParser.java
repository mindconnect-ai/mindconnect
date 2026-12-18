package ai.mindconnect.agent.tools.document;

import ai.mindconnect.agent.tools.web.HtmlToMarkdown;
import ai.mindconnect.agent.tools.web.WebPageText;
import org.apache.tika.Tika;
import org.apache.tika.exception.TikaException;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;

/** A file on disk as text: HTML as Markdown, text as it is, everything else through Tika — cut at {@link WebPageText#MAX_CHARS}. */
public class DocumentParser {

    private static final Tika TIKA = new Tika();

    public static String parseFile(Path file) throws IOException, TikaException {
        String contentType = Files.probeContentType(file);
        try (InputStream in = Files.newInputStream(file)) {
            if (contentType != null && contentType.contains("text/html")) {
                Document doc = Jsoup.parse(in, null, file.toUri().toString());
                return WebPageText.truncate(HtmlToMarkdown.convert(doc));
            } else if (contentType == null || contentType.startsWith("text/")) {
                return WebPageText.truncate(Files.readString(file));
            } else {
                return WebPageText.truncate(TIKA.parseToString(in));
            }
        }
    }
}
