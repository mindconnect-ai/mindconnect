package ai.mindconnect.agent.tools.web;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Optional;

import ai.mindconnect.agent.tool.port.out.DocumentTextReader;
import com.sun.net.httpserver.HttpServer;
import okhttp3.OkHttpClient;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** web_read reads HTML and text itself and hands documents to a reader — or says that none is there. */
class WebReadToolTest {

    private HttpServer server;

    @BeforeEach
    void serve() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        page("/page.html", "text/html; charset=utf-8",
                "<html><head><title>Prices</title></head><body><h1>Plans</h1><p>The pro plan costs "
                        + "<a href=\"/pro\">CHF 249</a>.</p></body></html>");
        page("/notes.txt", "text/plain; charset=utf-8", "Plain notes, read as they are.");
        page("/report.pdf", "application/pdf", "%PDF-1.4 not really");
        server.start();
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    private void page(String path, String contentType, String body) {
        server.createContext(path, exchange -> {
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", contentType);
            exchange.sendResponseHeaders(200, bytes.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(bytes);
            }
        });
    }

    private String url(String path) {
        return "http://127.0.0.1:" + server.getAddress().getPort() + path;
    }

    private static String read(WebReadTool tool, String url) {
        return tool.execute(Map.of("url", url));
    }

    @Test
    void an_html_page_is_read_as_markdown_without_a_document_reader() {
        String text = read(new WebReadTool(new OkHttpClient(), Optional.empty()), url("/page.html"));

        assertThat(text).contains("Title: Prices").contains("# Plans").contains("[CHF 249](" + url("/pro") + ")");
    }

    @Test
    void plain_text_is_read_without_a_document_reader() {
        String text = read(new WebReadTool(new OkHttpClient(), Optional.empty()), url("/notes.txt"));

        assertThat(text).contains("Plain notes, read as they are.");
    }

    @Test
    void a_document_without_a_reader_says_what_is_missing() {
        String text = read(new WebReadTool(new OkHttpClient(), Optional.empty()), url("/report.pdf"));

        assertThat(text).startsWith("Error:").contains("a PDF document").contains("mc-agent-tools-document");
    }

    @Test
    void a_document_goes_to_the_reader_and_what_it_reads_is_the_answer() {
        DocumentTextReader reader = (url, contentType, body) ->
                Optional.of("read " + contentType + " of " + body.readAllBytes().length + " bytes");

        String text = read(new WebReadTool(new OkHttpClient(), Optional.of(reader)), url("/report.pdf"));

        assertThat(text).contains("URL: " + url("/report.pdf")).contains("read application/pdf of 19 bytes");
    }

    @Test
    void a_document_the_reader_cannot_read_is_said_so() {
        DocumentTextReader reader = (url, contentType, body) -> Optional.empty();

        String text = read(new WebReadTool(new OkHttpClient(), Optional.of(reader)), url("/report.pdf"));

        assertThat(text).startsWith("Error:").contains("cannot be read as text");
    }
}
