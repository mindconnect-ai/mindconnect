package ai.mindconnect.agent.admin.ui.rest;

import ai.mindconnect.agent.admin.ui.service.SessionFileFixture;
import ai.mindconnect.agent.UserId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.core.io.InputStreamResource;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletResponse;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import java.util.zip.ZipInputStream;

import static ai.mindconnect.agent.admin.ui.service.SessionFileFixture.SESSION;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * What the Files dialog's downloads carry over HTTP: the file's length, type and disposition, never sniffed, and a
 * folder as a zip written straight to the response — or the container's error for none.
 */
class SessionFilesUiControllerTest {

    @TempDir
    Path tmp;

    private final AtomicReference<UserId> caller = new AtomicReference<>();
    private SessionFilesUiController controller;
    private String root;

    @BeforeEach
    void setUp() throws Exception {
        root = SessionFileFixture.directory(tmp);
        controller = new SessionFilesUiController(
                SessionFileFixture.service(root, () -> Optional.ofNullable(caller.get())));
    }

    @Test
    void theOwnerDownloadsAFileTheAgentWrote() throws Exception {
        actAs("alice");

        ResponseEntity<InputStreamResource> response = controller.content(SESSION, root, "out/result.csv", true);

        assertThat(response.getStatusCode().value()).isEqualTo(200);
        assertThat(response.getHeaders().getFirst("Content-Disposition")).startsWith("attachment").contains("result.csv");
        assertThat(response.getHeaders().getContentType().toString()).isEqualTo("application/octet-stream");
        assertThat(response.getHeaders().getContentLength()).isEqualTo(9);
        assertThat(body(response)).isEqualTo("total\n60\n");
    }

    @Test
    void aNameWithUmlautsArrivesWhole_inTheFileAndInTheZipDownload() throws Exception {
        Files.createDirectories(Path.of(root, "Übersicht"));
        Files.writeString(Path.of(root, "Übersicht/Bericht für März.csv"), "total\n60\n");
        actAs("alice");

        String file = controller.content(SESSION, root, "Übersicht/Bericht für März.csv", true)
                .getHeaders().getFirst("Content-Disposition");
        var zip = new MockHttpServletResponse();
        controller.zip(SESSION, root, "Übersicht", zip);

        // Header values travel as ISO-8859-1; only the RFC 5987 form carries the name as UTF-8.
        assertThat(file).contains("filename*=UTF-8''Bericht%20f%C3%BCr%20M%C3%A4rz.csv").doesNotContain("ü");
        assertThat(zip.getHeader("Content-Disposition")).contains("filename*=UTF-8''%C3%9Cbersicht.zip");
    }

    @Test
    void htmlIsViewedAsItsSource() throws Exception {
        actAs("alice");

        ResponseEntity<InputStreamResource> response = controller.content(SESSION, root, "page.html", false);

        assertThat(response.getHeaders().getContentType().toString()).startsWith("text/plain");
        assertThat(response.getHeaders().getFirst("Content-Disposition")).startsWith("inline");
        assertThat(response.getHeaders().getFirst("X-Content-Type-Options")).isEqualTo("nosniff");
        assertThat(body(response)).contains("<script>");
    }

    @Test
    void theOwnerDownloadsAFolderAsAZip() throws Exception {
        actAs("alice");
        var response = new MockHttpServletResponse();

        controller.zip(SESSION, root, "out", response);

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(response.getContentType()).isEqualTo("application/zip");
        assertThat(response.getHeader("X-Content-Type-Options")).isEqualTo("nosniff");
        assertThat(response.getHeader("Content-Disposition")).startsWith("attachment").contains("out.zip");
        try (var zip = new ZipInputStream(new ByteArrayInputStream(response.getContentAsByteArray()))) {
            assertThat(zip.getNextEntry().getName()).isEqualTo("out/");
            assertThat(zip.getNextEntry().getName()).isEqualTo("out/result.csv");
            assertThat(new String(zip.readAllBytes(), StandardCharsets.UTF_8)).isEqualTo("total\n60\n");
        }
    }

    @Test
    void nobodyElseZipsAFolder_andNothingOutsideIsZipped() throws Exception {
        actAs("bob");
        var asBob = new MockHttpServletResponse();
        controller.zip(SESSION, root, "out", asBob);
        assertThat(asBob.getStatus()).isEqualTo(404);

        actAs("alice");
        var outside = new MockHttpServletResponse();
        controller.zip(SESSION, root, "..", outside);
        assertThat(outside.getStatus()).isEqualTo(404);
    }

    private void actAs(String user) {
        caller.set(UserId.of(user));
    }

    private static String body(ResponseEntity<InputStreamResource> response) throws Exception {
        try (InputStream in = response.getBody().getInputStream()) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
