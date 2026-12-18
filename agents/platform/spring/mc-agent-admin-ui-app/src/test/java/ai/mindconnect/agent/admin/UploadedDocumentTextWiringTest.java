package ai.mindconnect.agent.admin;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import ai.mindconnect.agent.tools.vector.FileTextReader;

/**
 * A Word file uploaded to a vector store, through the REST API or {@code vector_ingest_file}, is read
 * by the document module's reader, which this app brings on its class path, not as raw bytes.
 */
class UploadedDocumentTextWiringTest {

    @TempDir
    Path dir;

    @Test
    void a_word_file_is_read_as_its_text_by_the_document_module() throws Exception {
        Path word = dir.resolve("handbook.docx");
        try (XWPFDocument document = new XWPFDocument(); OutputStream out = Files.newOutputStream(word)) {
            document.createParagraph().createRun().setText("Holidays are booked in the portal.");
            document.write(out);
        }

        String text = FileTextReader.chained(Optional.empty()).read(word);

        assertThat(text).contains("Holidays are booked in the portal.").doesNotContain("PK");
    }
}
