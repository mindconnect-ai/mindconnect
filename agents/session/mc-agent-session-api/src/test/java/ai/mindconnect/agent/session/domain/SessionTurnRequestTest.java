package ai.mindconnect.agent.session.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.ContentPart;

class SessionTurnRequestTest {

    @TempDir
    Path folder;

    @Test
    void files_go_beside_the_text_as_the_part_their_extension_says() throws IOException {
        Path picture = Files.write(folder.resolve("chart.png"), new byte[] {1, 2});
        Path voice = Files.write(folder.resolve("note.mp3"), new byte[] {3});
        Path report = Files.writeString(folder.resolve("report.pdf"), "%PDF");

        TurnRequest request = SessionTurnRequest.text("Look at these").withFiles(picture, voice, report)
                .in(SessionId.of("s1"));

        assertThat(request.sessionId()).isEqualTo(SessionId.of("s1"));
        assertThat(request.text()).isEqualTo("Look at these");
        assertThat(request.input()).hasSize(4);
        assertThat(request.input().get(1)).isInstanceOfSatisfying(ContentPart.Image.class,
                image -> assertThat(image.name()).isEqualTo("chart.png"));
        assertThat(request.input().get(2)).isInstanceOf(ContentPart.Audio.class);
        assertThat(request.input().get(3)).isInstanceOfSatisfying(ContentPart.Document.class,
                document -> assertThat(document.name()).isEqualTo("report.pdf"));
    }

    @Test
    void a_file_no_model_reads_is_refused() throws IOException {
        Path archive = Files.write(folder.resolve("backup.zip"), new byte[] {0});

        assertThatThrownBy(() -> SessionTurnRequest.text("Unpack").withFiles(archive))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("backup.zip");
    }
}
