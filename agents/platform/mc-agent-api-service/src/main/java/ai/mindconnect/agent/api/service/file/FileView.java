package ai.mindconnect.agent.api.service.file;

import ai.mindconnect.filestore.domain.StoredFile;

/**
 * A stored file as the REST API answers it, in the API's one spelling of a file: its {@code id}, {@code name},
 * {@code mediaType}, {@code sizeBytes}, {@code createdAt} and the {@code userId} it belongs to — absent for a file
 * stored on nobody's behalf. The file store keeps its own form.
 */
public record FileView(String id, String name, String mediaType, long sizeBytes, java.time.Instant createdAt,
                       String userId) {

    public static FileView of(StoredFile file) {
        return new FileView(file.id().value(), file.name(), file.contentType(), file.size(), file.createdAt(),
                file.creator());
    }
}
