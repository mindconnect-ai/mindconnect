package ai.mindconnect.agent.admin.ui.session;

import ai.mindconnect.ui.endpoint.UiResponse;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.common.DomainException;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

import static ai.mindconnect.agent.admin.ui.session.SessionFileFixture.SESSION;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The Files dialog hands the session's owner what the agent left in the
 * session's directories — and nobody else anything.
 */
class SessionFileUiServiceTest {

    @TempDir
    Path tmp;

    private final AtomicReference<UserId> caller = new AtomicReference<>();
    private SessionFileUiService service;
    private String root;

    @BeforeEach
    void setUp() throws Exception {
        root = SessionFileFixture.directory(tmp);
        service = SessionFileFixture.service(root, () -> Optional.ofNullable(caller.get()));
    }

    @Test
    void theOwnerDownloadsAFileTheAgentWrote() throws Exception {
        actAs("alice");

        UiResponse.File file = (UiResponse.File) service.content(SESSION, root, "out/result.csv", true);

        assertThat(file.name()).isEqualTo("result.csv");
        assertThat(file.attachment()).isTrue();
        assertThat(file.contentType()).isEqualTo("application/octet-stream");
        assertThat(file.size()).isEqualTo(9);
        assertThat(body(file)).isEqualTo("total\n60\n");
    }

    @Test
    void htmlIsViewedAsItsSource() throws Exception {
        actAs("alice");

        UiResponse.File file = (UiResponse.File) service.content(SESSION, root, "page.html", false);

        assertThat(file.contentType()).isEqualTo("text/plain;charset=UTF-8");
        assertThat(file.attachment()).isFalse();
        assertThat(body(file)).contains("<script>");
    }

    @Test
    void svg_and_xml_are_shown_as_their_source_never_rendered_in_the_admin_origin() throws Exception {
        Files.writeString(Path.of(root, "logo.svg"), "<svg onload=\"alert(1)\"/>");
        Files.writeString(Path.of(root, "feed.xml"), "<?xml version=\"1.0\"?><x/>");
        actAs("alice");

        for (String name : List.of("logo.svg", "feed.xml", "page.html")) {
            UiResponse.File file = (UiResponse.File) service.content(SESSION, root, name, false);
            assertThat(file.contentType()).as(name).isEqualTo("text/plain;charset=UTF-8");
        }
    }

    @Test
    void a_type_not_known_to_be_safe_is_only_downloaded() throws Exception {
        Files.writeString(Path.of(root, "tool.xhtml"), "<html/>");
        actAs("alice");

        UiResponse.File file = (UiResponse.File) service.content(SESSION, root, "tool.xhtml", false);

        assertThat(file.contentType()).isEqualTo("application/octet-stream");
        assertThat(file.attachment()).isTrue();
    }

    @Test
    void theOwnerBrowsesTheSessionsDirectories() {
        actAs("alice");

        assertThat(service.browse(SESSION, false)).isInstanceOf(UiResponse.Page.class);
        assertThat(service.browse(SESSION, true)).isInstanceOf(UiResponse.Patch.class);
        assertThat(service.folder(SESSION, root, "out")).isNotNull();
        assertNotFound(() -> service.folder(SESSION, root, ".."));
    }

    @Test
    void somebodyElseFindsNothing() {
        actAs("bob");

        assertNotFound(() -> service.browse(SESSION, true));
        assertNotFound(() -> service.folder(SESSION, root, "out"));
        assertNotFound(() -> service.content(SESSION, root, "out/result.csv", true));
        assertThat(service.zip(SESSION, root, "out")).isInstanceOf(UiResponse.NotFound.class);
    }

    @Test
    void nobodySignedInFindsNothing() {
        assertNotFound(() -> service.browse(SESSION, false));
    }

    @Test
    void aPathOutOfTheDirectoriesIsNotFound() throws Exception {
        Files.writeString(tmp.resolve("secret.txt"), "not yours");
        actAs("alice");

        assertNotFound(() -> service.content(SESSION, root, "../secret.txt", true));
        assertNotFound(() -> service.content(SESSION, tmp.toRealPath().toString(), "secret.txt", true));
        assertThat(service.zip(SESSION, root, "..")).isInstanceOf(UiResponse.NotFound.class);
    }

    @Test
    void theOwnerOpensAFile_textInAnEditor_anImageAsAPicture_anOfficeFileOnlyToDownload() throws Exception {
        Files.write(Path.of(root, "out/chart.png"), new byte[]{(byte) 0x89, 'P', 'N', 'G', 0});
        Files.writeString(Path.of(root, "out/deck.pptx"), "PK looks like text");
        actAs("alice");

        String office = json(service.view(SESSION, root, "out/deck.pptx"));
        assertThat(office).doesNotContain("\"files-editor\"").contains("Download it to open it");

        String text = json(service.view(SESSION, root, "out/result.csv"));
        assertThat(text).contains("\"files-editor\"").contains("total\\n60\\n").contains("\"files-viewer\"");

        String image = json(service.view(SESSION, root, "out/chart.png"));
        assertThat(image).contains("\"files-viewer-image\"").contains("/content?root=").doesNotContain("\"files-editor\"");

        String gone = json(service.view(SESSION, root, "../secret.txt"));
        assertThat(gone).contains("The file is gone.");
    }

    @Test
    void theOwnerSavesAFile_andDeletesFilesAndFolders() throws Exception {
        actAs("alice");

        assertThat(json(service.save(SESSION, root, "out/result.csv", Map.of("content", "total\n70\n"))))
                .contains("Saved result.csv");
        assertThat(Path.of(root, "out/result.csv")).hasContent("total\n70\n");

        assertThat(json(service.delete(SESSION, root, "page.html"))).contains("Deleted page.html");
        assertThat(Path.of(root, "page.html")).doesNotExist();

        service.delete(SESSION, root, "out");
        assertThat(Path.of(root, "out")).doesNotExist();

        assertThat(json(service.delete(SESSION, root, ""))).contains("Nothing to delete");
        assertThat(Path.of(root)).exists();
    }

    @Test
    void nobodyElseOpensSavesOrDeletes() throws Exception {
        actAs("bob");

        assertThat(json(service.view(SESSION, root, "out/result.csv"))).doesNotContain("total");
        assertNotFound(() -> service.save(SESSION, root, "out/result.csv", Map.of("content", "x")));
        assertNotFound(() -> service.delete(SESSION, root, "out"));
        assertThat(Path.of(root, "out/result.csv")).hasContent("total\n60\n");
    }

    private static void assertNotFound(ThrowingCallable call) {
        assertThatThrownBy(call)
                .isInstanceOfSatisfying(DomainException.class, e -> assertThat(e.code()).isEqualTo("NOT_FOUND"));
    }

    private static String json(Object body) throws Exception {
        return new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(body);
    }

    private void actAs(String user) {
        caller.set(UserId.of(user));
    }

    private static String body(UiResponse.File file) throws Exception {
        try (InputStream in = file.content().open()) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
