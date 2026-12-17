package ai.mindconnect.agent.tools.web;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import ai.mindconnect.agent.tool.port.out.DocumentTextReader;
import com.sun.net.httpserver.HttpServer;
import okhttp3.OkHttpClient;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** web_read hands every body to its reader chain — jsoup last — and cuts what comes back to the query. */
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

    /** web_read with {@code before} ahead of the HTML reader, as the factory builds it, internal addresses allowed: the pages are served on loopback. */
    private static WebReadTool tool(DocumentTextReader... before) {
        List<DocumentTextReader> chain = new java.util.ArrayList<>(List.of(before));
        chain.add(new HtmlTextReader());
        return new WebReadTool(new OkHttpClient(), DocumentTextReader.combined(chain), true);
    }

    /** A reader that claims one type and answers with {@code text}. */
    private static DocumentTextReader claiming(String type, String text) {
        return new DocumentTextReader() {
            @Override public boolean canRead(String contentType) {
                return HtmlTextReader.mediaType(contentType).equals(type);
            }

            @Override public Optional<String> read(String url, String contentType, InputStream body) {
                return Optional.of(text);
            }
        };
    }

    @Test
    void an_html_page_is_read_as_markdown_without_any_other_reader() {
        String text = tool().execute(Map.of("url", url("/page.html")));

        assertThat(text).contains("# Prices").contains("# Plans").contains("[CHF 249](" + url("/pro") + ")")
                .doesNotContain("Links found on this page");
    }

    @Test
    void the_link_list_is_shown_only_when_asked_for() {
        String text = tool().execute(Map.of("url", url("/page.html"), "create_link_list", true));

        assertThat(text).contains("## Links found on this page").contains("- [CHF 249](" + url("/pro") + ")");
        assertThat(tool().execute(Map.of("url", url("/page.html"), "createLinkList", true)))
                .as("the name of before 0.9.0").contains("## Links found on this page");
    }

    @Test
    void plain_text_is_read_without_any_other_reader() {
        assertThat(tool().execute(Map.of("url", url("/notes.txt")))).contains("Plain notes, read as they are.");
    }

    @Test
    void a_type_nobody_reads_says_what_is_missing() {
        String text = tool().execute(Map.of("url", url("/report.pdf")));

        assertThat(text).startsWith("Error:").contains("application/pdf").contains("mc-agent-tools-document");
    }

    @Test
    void a_pdf_goes_to_the_reader_that_claims_it_and_html_stays_with_jsoup() {
        WebReadTool tool = tool(claiming("application/pdf", "The quarterly report."));

        assertThat(tool.execute(Map.of("url", url("/report.pdf")))).contains("The quarterly report.");
        assertThat(tool.execute(Map.of("url", url("/page.html")))).contains("# Plans");
    }

    @Test
    void a_reader_that_claims_html_reads_html_in_jsoups_place() {
        WebReadTool tool = tool(claiming("text/html", "Read by another reader."));

        assertThat(tool.execute(Map.of("url", url("/page.html")))).contains("Read by another reader.")
                .doesNotContain("# Plans");
    }

    @Test
    void the_cut_to_the_query_applies_to_a_pdf_too() {
        StringBuilder long_ = new StringBuilder();
        for (int i = 0; i < 400; i++) {
            long_.append("Paragraph ").append(i).append(" talks about the weather and the harbour.\n\n");
        }
        long_.append("The licence fee is CHF 249 per seat and year.\n\n");
        WebReadTool tool = tool(claiming("application/pdf", long_.toString()));

        String text = tool.execute(Map.of("url", url("/report.pdf"), "query", "licence fee per seat"));

        assertThat(text).contains("CHF 249 per seat").hasSizeLessThan(long_.length());
    }
}
