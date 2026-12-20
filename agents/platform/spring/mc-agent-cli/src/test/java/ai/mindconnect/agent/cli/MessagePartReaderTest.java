package ai.mindconnect.agent.cli;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.ContentPart;

class MessagePartReaderTest {

    private static final SessionId SESSION = SessionId.of("s1");

    @TempDir
    Path project;

    private List<ContentPart> parts(String message) {
        return new MessagePartReader(project).request(SESSION, message).input();
    }

    private List<String> imageNames(String message) {
        return parts(message).stream().filter(ContentPart.Image.class::isInstance)
                .map(part -> ((ContentPart.Image) part).name()).toList();
    }

    private Path image(String name) throws IOException {
        Path file = project.resolve(name);
        Files.createDirectories(file.getParent());
        return Files.write(file, new byte[] {1, 2, 3});
    }

    @Test
    void a_message_without_an_image_is_its_text() {
        assertThat(parts("Fix the parser.")).containsExactly(ContentPart.text("Fix the parser."));
    }

    @Test
    void an_image_named_in_the_message_goes_with_its_text_which_stays_as_typed() throws IOException {
        image("shots/error.png");

        List<ContentPart> parts = parts("Why does shots/error.png show this?");

        assertThat(parts.getFirst()).isEqualTo(ContentPart.text("Why does shots/error.png show this?"));
        assertThat(imageNames("Why does shots/error.png show this?")).containsExactly("error.png");
        assertThat(imageNames("What is in shots/error.png?")).containsExactly("error.png");
        assertThat(imageNames("Compare (shots/error.png), please.")).isEmpty();
    }

    @Test
    void a_path_is_read_absolute_quoted_or_with_escaped_spaces_as_a_terminal_types_a_dropped_file() throws IOException {
        Path spaced = image("my shots/first one.PNG");
        image("b.jpeg");

        assertThat(imageNames(spaced.toString().replace(" ", "\\ ") + " and 'my shots/first one.PNG' and \"b.jpeg\""))
                .containsExactly("first one.PNG", "first one.PNG", "b.jpeg");
    }

    @Test
    void a_word_that_ends_like_an_image_and_names_no_file_is_text() throws IOException {
        Files.writeString(project.resolve("notes.txt"), "x");

        assertThat(imageNames("Create logo.png from notes.txt, see https://example.org/a.png")).isEmpty();
    }

    @Test
    void an_image_too_large_is_not_sent() throws IOException {
        Files.write(project.resolve("huge.png"), new byte[(int) MessagePartReader.MAX_IMAGE_BYTES + 1]);

        assertThatThrownBy(() -> parts("See huge.png")).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("huge.png is larger than 10 MB");
    }
}
