package ai.mindconnect.agent.api.rest.controller;

import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.InvalidMediaTypeException;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

import java.nio.charset.StandardCharsets;

/**
 * The start of every answer that hands out a file: its content type, served as bytes when the
 * recorded one does not parse, and its name in a {@code Content-Disposition} that survives quotes
 * and non-ASCII characters in it.
 */
public final class StoredFileResponse {

    private StoredFileResponse() {
    }

    /**
     * @param inline whether a browser should show the file rather than save it
     */
    public static ResponseEntity.BodyBuilder ok(String filename, String contentType, boolean inline) {
        ContentDisposition.Builder disposition = inline ? ContentDisposition.inline() : ContentDisposition.attachment();
        return ResponseEntity.ok()
                .contentType(mediaType(contentType))
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        disposition.filename(filename, StandardCharsets.UTF_8).build().toString());
    }

    static MediaType mediaType(String contentType) {
        if (contentType == null || contentType.isBlank()) return MediaType.APPLICATION_OCTET_STREAM;
        try {
            return MediaType.parseMediaType(contentType);
        } catch (InvalidMediaTypeException odd) {
            return MediaType.APPLICATION_OCTET_STREAM;
        }
    }
}
