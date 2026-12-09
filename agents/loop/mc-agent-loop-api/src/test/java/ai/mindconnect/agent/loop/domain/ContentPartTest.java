package ai.mindconnect.agent.loop.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import ai.mindconnect.agent.loop.domain.ContentPart.MediaSource;

class ContentPartTest {

    private static final byte[] BYTES = {1, 2, 3};
    private static final String ENCODED = Base64.getEncoder().encodeToString(BYTES);

    @TempDir
    Path directory;

    @Test
    void text_is_the_shorthand_for_a_text_part() {
        assertThat(ContentPart.text("Hello")).isEqualTo(new ContentPart.Text("Hello"));
    }

    @Test
    void an_image_from_bytes_and_from_a_file_is_carried_inline_and_a_file_names_it() throws IOException {
        assertThat(ContentPart.Image.of(BYTES, "image/png").source())
                .isEqualTo(new MediaSource.Inline(ENCODED, "image/png"));

        ContentPart.Image read = ContentPart.Image.of(file("owl.JPG"));

        assertThat(read.source()).isEqualTo(new MediaSource.Inline(ENCODED, "image/jpeg"));
        assertThat(read.name()).isEqualTo("owl.JPG");
    }

    @Test
    void a_document_from_bytes_and_from_a_file_is_carried_inline_under_its_name() throws IOException {
        assertThat(ContentPart.Document.of(BYTES, "application/pdf", "report.pdf"))
                .isEqualTo(new ContentPart.Document(new MediaSource.Inline(ENCODED, "application/pdf"), "report.pdf"));
        assertThat(ContentPart.Document.of(file("report.pdf")))
                .isEqualTo(new ContentPart.Document(new MediaSource.Inline(ENCODED, "application/pdf"), "report.pdf"));
        assertThat(ContentPart.Document.of(file("notes.md")).source())
                .isEqualTo(new MediaSource.Inline(ENCODED, "text/markdown"));
    }

    @Test
    void audio_from_bytes_and_from_a_file_is_carried_inline() throws IOException {
        assertThat(ContentPart.Audio.of(BYTES, "audio/wav"))
                .isEqualTo(new ContentPart.Audio(new MediaSource.Inline(ENCODED, "audio/wav")));
        assertThat(ContentPart.Audio.of(file("call.mp3")))
                .isEqualTo(new ContentPart.Audio(new MediaSource.Inline(ENCODED, "audio/mpeg")));
    }

    @Test
    void a_file_of_a_kind_no_model_reads_is_refused_and_a_missing_one_cannot_be_read() throws IOException {
        Path archive = file("data.zip");

        assertThatThrownBy(() -> ContentPart.Image.of(archive)).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("data.zip");
        assertThatThrownBy(() -> ContentPart.Document.of(archive)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ContentPart.Audio.of(archive)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ContentPart.Document.of(directory.resolve("missing.pdf")))
                .isInstanceOf(UncheckedIOException.class);
    }

    private Path file(String name) throws IOException {
        return Files.write(directory.resolve(name), BYTES);
    }
    @Test
    void the_media_type_follows_from_the_extension_in_any_case() {
        assertThat(ContentPart.mediaTypeOf(Path.of("dir/Report.PDF"))).isEqualTo("application/pdf");
        assertThat(ContentPart.mediaTypeOf(Path.of("photo.jpeg"))).isEqualTo("image/jpeg");
        assertThat(ContentPart.mediaTypeOf(Path.of("voice.m4a"))).isEqualTo("audio/mp4");
        assertThat(ContentPart.mediaTypeOf(Path.of("notes"))).isEqualTo("application/octet-stream");
        assertThat(ContentPart.mediaTypeOf(Path.of("archive.zip"))).isEqualTo("application/octet-stream");
    }

    @Test
    void a_known_type_of_another_kind_is_not_read_as_an_image() throws IOException {
        Path svg = Files.writeString(directory.resolve("logo.svg"), "<svg/>");

        assertThatThrownBy(() -> ContentPart.Image.of(svg)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ContentPart.Audio.of(svg)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ContentPart.Document.of(svg)).isInstanceOf(IllegalArgumentException.class);
    }
}
