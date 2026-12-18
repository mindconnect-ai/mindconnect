package ai.mindconnect.agent.tools.document;

import ai.mindconnect.agent.tool.domain.ToolRequest;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.util.Map;
import java.util.Optional;
import java.util.ServiceLoader;

import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.tool.port.out.DocumentTextReader;
import ai.mindconnect.agent.tool.port.out.ToolEnvironment;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolOutput;
import ai.mindconnect.agent.tools.web.WebReadToolFactory;
import com.sun.net.httpserver.HttpServer;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** The Tika reader reads a PDF, the ServiceLoader finds it, and web_read reads a PDF from the web with it. */
class TikaDocumentTextReaderTest {

    /** A one-page PDF that says {@code text}. */
    private static byte[] pdf(String text) throws IOException {
        try (PDDocument document = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            PDPage page = new PDPage();
            document.addPage(page);
            try (PDPageContentStream content = new PDPageContentStream(document, page)) {
                content.beginText();
                content.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 12);
                content.newLineAtOffset(72, 700);
                content.showText(text);
                content.endText();
            }
            document.save(out);
            return out.toByteArray();
        }
    }

    @Test
    void a_pdf_is_read_as_its_text() throws IOException {
        Optional<String> text = new TikaDocumentTextReader().read("https://example.com/report.pdf", "application/pdf",
                new ByteArrayInputStream(pdf("The pro plan costs CHF 249.")));

        assertThat(text).hasValueSatisfying(read -> assertThat(read).contains("The pro plan costs CHF 249."));
    }

    @Test
    void it_claims_documents_and_never_html_or_plain_text() {
        TikaDocumentTextReader reader = new TikaDocumentTextReader();

        assertThat(reader.canRead("application/pdf")).isTrue();
        assertThat(reader.canRead("application/vnd.openxmlformats-officedocument.wordprocessingml.document")).isTrue();
        assertThat(reader.canRead("application/vnd.oasis.opendocument.text")).isTrue();
        assertThat(reader.canRead("application/msword; charset=binary")).isTrue();
        assertThat(reader.canRead("application/octet-stream")).as("told from the bytes").isTrue();
        assertThat(reader.canRead("text/html; charset=utf-8")).isFalse();
        assertThat(reader.canRead("text/plain")).isFalse();
        assertThat(reader.canRead("application/xhtml+xml")).isFalse();
    }

    @Test
    void the_service_loader_finds_the_reader_where_this_module_is_on_the_classpath() {
        assertThat(ServiceLoader.load(DocumentTextReader.class).findFirst())
                .hasValueSatisfying(reader -> assertThat(reader).isInstanceOf(TikaDocumentTextReader.class));
    }

    @Test
    void web_read_reads_a_pdf_from_the_web_with_it() throws IOException {
        byte[] report = pdf("Quarterly revenue grew by 12 percent.");
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/report.pdf", exchange -> {
            exchange.getResponseHeaders().add("Content-Type", "application/pdf");
            exchange.sendResponseHeaders(200, report.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(report);
            }
        });
        server.start();
        try {
            WebReadToolFactory factory = new WebReadToolFactory();
            factory.bind(new ToolEnvironment() {
                @Override public <T> Optional<T> find(Class<T> type) { return Optional.empty(); }
                // The PDF is served on loopback, which web_read refuses unless the operator allows it.
                @Override public Optional<String> findString(String key) {
                    return key.equals(WebReadToolFactory.INTERNAL_ADDRESSES.key()) ? Optional.of("true") : Optional.empty();
                }
            });
            String url = "http://127.0.0.1:" + server.getAddress().getPort() + "/report.pdf";

            ToolOutput output = factory.create(new ToolRequest(ToolBinding.of("web_read"), Optional.empty())).orElseThrow()
                    .execute(ToolCall.of("c1", "web_read", Map.of("url", url)));

            assertThat(output).isInstanceOfSatisfying(ToolOutput.Completed.class,
                    read -> assertThat(read.text()).contains("Quarterly revenue grew by 12 percent."));
        } finally {
            server.stop(0);
        }
    }
}
