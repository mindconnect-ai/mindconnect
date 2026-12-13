package ai.mindconnect.agent.api.rest.controller;

import org.junit.jupiter.api.Test;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

import static org.assertj.core.api.Assertions.assertThat;

class StoredFileResponseTest {

    @Test
    void aNameWithQuotesAndUmlautsComesBackWhole() {
        ResponseEntity<Void> response = StoredFileResponse.ok("Bericht \"Q4\" Zürich.pdf", "application/pdf", false).build();

        ContentDisposition disposition = response.getHeaders().getContentDisposition();
        assertThat(disposition.isAttachment()).isTrue();
        assertThat(disposition.getFilename()).isEqualTo("Bericht \"Q4\" Zürich.pdf");
        assertThat(response.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_PDF);
    }

    @Test
    void anOddOrMissingContentTypeIsServedAsBytes_andInlineIsInline() {
        ResponseEntity<Void> odd = StoredFileResponse.ok("a.bin", "not a type", true).build();
        ResponseEntity<Void> none = StoredFileResponse.ok("a.bin", null, true).build();

        assertThat(odd.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_OCTET_STREAM);
        assertThat(none.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_OCTET_STREAM);
        assertThat(odd.getHeaders().getFirst(HttpHeaders.CONTENT_DISPOSITION)).startsWith("inline");
    }
}
