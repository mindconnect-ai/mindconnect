package ai.mindconnect.agent.tools.vector;

import ai.mindconnect.agent.tool.port.out.DocumentTextReader;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

class FileTextReaderTest {

    @TempDir
    Path dir;

    @Test
    void without_readers_a_file_is_read_as_utf8_text() throws Exception {
        Path notes = Files.writeString(dir.resolve("notes.md"), "# Über\nText");

        assertThat(FileTextReader.plainText().read(notes)).isEqualTo("# Über\nText");
        assertThat(FileTextReader.chained(Optional.empty()).read(notes)).isEqualTo("# Über\nText");
    }

    @Test
    void the_hosts_reader_reads_the_types_it_claims_and_plain_text_the_rest() throws Exception {
        DocumentTextReader pdf = new DocumentTextReader() {
            @Override
            public boolean canRead(String contentType) {
                return contentType.equals("application/pdf");
            }

            @Override
            public Optional<String> read(String url, String contentType, InputStream body) {
                return Optional.of("read as pdf: " + url.substring(url.lastIndexOf('/') + 1));
            }
        };
        FileTextReader reader = FileTextReader.chained(Optional.of(pdf));

        assertThat(reader.read(Files.writeString(dir.resolve("report.pdf"), "%PDF")))
                .isEqualTo("read as pdf: report.pdf");
        assertThat(reader.read(Files.writeString(dir.resolve("notes.txt"), "plain"))).isEqualTo("plain");
    }
}
