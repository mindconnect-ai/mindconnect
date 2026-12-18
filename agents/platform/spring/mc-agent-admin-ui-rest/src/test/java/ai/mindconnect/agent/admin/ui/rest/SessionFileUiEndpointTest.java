package ai.mindconnect.agent.admin.ui.rest;

import ai.mindconnect.agent.admin.ui.AdminUi;
import ai.mindconnect.agent.admin.ui.session.SessionFileFixture;
import ai.mindconnect.agent.admin.ui.session.SessionFileUiService;
import ai.mindconnect.agent.admin.ui.session.SessionFileBinding;
import ai.mindconnect.ui.endpoint.UiRouter;
import ai.mindconnect.ui.endpoint.spring.UiEndpointRouterFunction;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import ai.mindconnect.agent.UserId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.web.MockHttpServletResponse;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import java.util.zip.ZipInputStream;

import static ai.mindconnect.agent.admin.ui.session.SessionFileFixture.SESSION;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/**
 * What the Files dialog's downloads carry over HTTP, through the endpoints of {@link SessionFileUiService}: the
 * file's length, type and disposition, never sniffed, and a folder as a zip written straight to the response — or
 * not found for none.
 */
class SessionFileUiEndpointTest {

    @TempDir
    Path tmp;

    private final AtomicReference<UserId> caller = new AtomicReference<>();
    private MockMvc mvc;
    private String root;

    @BeforeEach
    void setUp() throws Exception {
        root = SessionFileFixture.directory(tmp);
        SessionFileUiService service = SessionFileFixture.service(root, () -> Optional.ofNullable(caller.get()));
        var router = AdminUi.answerRefusals(new UiRouter().add(SessionFileBinding.bind(service)));
        mvc = MockMvcBuilders.routerFunctions(UiEndpointRouterFunction.of(router)).build();
    }

    @Test
    void theOwnerDownloadsAFileTheAgentWrote() throws Exception {
        actAs("alice");

        MockHttpServletResponse response = content("out/result.csv", true);

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(response.getHeader("Content-Disposition")).startsWith("attachment").contains("result.csv");
        assertThat(response.getContentType()).isEqualTo("application/octet-stream");
        assertThat(response.getHeader("Content-Length")).isEqualTo("9");
        assertThat(response.getHeader("X-Content-Type-Options")).isEqualTo("nosniff");
        assertThat(response.getContentAsString(StandardCharsets.UTF_8)).isEqualTo("total\n60\n");
    }

    @Test
    void aNameWithUmlautsArrivesWhole_inTheFileAndInTheZipDownload() throws Exception {
        Files.createDirectories(Path.of(root, "Übersicht"));
        Files.writeString(Path.of(root, "Übersicht/Bericht für März.csv"), "total\n60\n");
        actAs("alice");

        String file = content("Übersicht/Bericht für März.csv", true).getHeader("Content-Disposition");
        MockHttpServletResponse zip = zip("Übersicht");

        // Header values travel as ISO-8859-1; only the RFC 5987 form carries the name as UTF-8.
        assertThat(file).contains("filename*=UTF-8''Bericht%20f%C3%BCr%20M%C3%A4rz.csv").doesNotContain("ü");
        assertThat(zip.getHeader("Content-Disposition")).contains("filename*=UTF-8''%C3%9Cbersicht.zip");
    }

    @Test
    void htmlIsViewedAsItsSource() throws Exception {
        actAs("alice");

        MockHttpServletResponse response = content("page.html", false);

        assertThat(response.getContentType()).startsWith("text/plain");
        assertThat(response.getHeader("Content-Disposition")).startsWith("inline");
        assertThat(response.getHeader("X-Content-Type-Options")).isEqualTo("nosniff");
        assertThat(response.getContentAsString(StandardCharsets.UTF_8)).contains("<script>");
    }

    @Test
    void aFileNobodyNamedIsABadRequest_andOneThatIsNotThereIsNotFound() throws Exception {
        actAs("alice");

        assertThat(mvc.perform(get("/admin/sessions/" + SESSION + "/files/content").param("root", root))
                .andReturn().getResponse().getStatus()).isEqualTo(400);
        assertThat(content("gone.txt", false).getStatus()).isEqualTo(404);
    }

    @Test
    void theOwnerDownloadsAFolderAsAZip() throws Exception {
        actAs("alice");
        MockHttpServletResponse response = zip("out");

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
        MockHttpServletResponse asBob = zip("out");
        assertThat(asBob.getStatus()).isEqualTo(404);

        actAs("alice");
        MockHttpServletResponse outside = zip("..");
        assertThat(outside.getStatus()).isEqualTo(404);
    }

    private void actAs(String user) {
        caller.set(UserId.of(user));
    }

    private MockHttpServletResponse zip(String path) throws Exception {
        return mvc.perform(get("/admin/sessions/" + SESSION + "/files/zip").param("root", root).param("path", path))
                .andReturn().getResponse();
    }

    private MockHttpServletResponse content(String path, boolean download) throws Exception {
        return mvc.perform(get("/admin/sessions/" + SESSION + "/files/content")
                .param("root", root).param("path", path).param("download", String.valueOf(download)))
                .andReturn().getResponse();
    }
}
