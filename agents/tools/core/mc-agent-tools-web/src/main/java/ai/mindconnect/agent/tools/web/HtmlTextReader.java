package ai.mindconnect.agent.tools.web;

import ai.mindconnect.agent.tool.port.out.DocumentTextReader;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Optional;

/**
 * HTML and plain text, read with jsoup: an HTML page becomes its title as a heading, its body as
 * Markdown with inline {@code [text](url)} links and, after {@link HtmlLinkExtractor#HEADING},
 * the list of the links in its body — which {@code web_read} shows only when asked for. Any other
 * {@code text/*} comes back as it is. Always the last reader {@code web_read} asks, so a page
 * is readable without any other module.
 */
public final class HtmlTextReader implements DocumentTextReader {

    @Override
    public boolean canRead(String contentType) {
        String type = mediaType(contentType);
        return type.equals("application/xhtml+xml") || type.startsWith("text/");
    }

    @Override
    public Optional<String> read(String url, String contentType, InputStream body) throws IOException {
        String type = mediaType(contentType);
        Charset charset = charset(contentType);
        if (type.equals("text/html") || type.equals("application/xhtml+xml")) {
            Document doc = Jsoup.parse(body, charset == null ? null : charset.name(), url);
            String title = doc.title().isBlank() ? "" : "# " + doc.title() + "\n\n";
            return Optional.of(title + HtmlToMarkdown.convert(doc) + HtmlLinkExtractor.extract(doc));
        }
        return Optional.of(new String(body.readAllBytes(), charset == null ? StandardCharsets.UTF_8 : charset));
    }

    /** The media type alone, lower case: {@code text/html} of {@code text/html; charset=utf-8}. */
    static String mediaType(String contentType) {
        if (contentType == null) return "";
        int parameter = contentType.indexOf(';');
        return (parameter < 0 ? contentType : contentType.substring(0, parameter)).strip().toLowerCase(Locale.ROOT);
    }

    private static Charset charset(String contentType) {
        if (contentType == null) return null;
        for (String part : contentType.split(";")) {
            String parameter = part.strip();
            if (parameter.toLowerCase(Locale.ROOT).startsWith("charset=")) {
                try {
                    return Charset.forName(parameter.substring("charset=".length()).replace("\"", "").strip());
                } catch (IllegalArgumentException unknown) {
                    return null;
                }
            }
        }
        return null;
    }
}
