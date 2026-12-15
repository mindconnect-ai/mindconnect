package ai.mindconnect.agent.api.service.session;

import ai.mindconnect.agent.management.domain.SessionAttachment;

import java.util.Map;

/**
 * A file attached to a chat session, as the REST API lists it.
 *
 * @param fileId    the file's id in the file store; {@code null} for a file only named
 * @param name      the name the session holds it under
 * @param mediaType its media type, {@code null} when unknown
 * @param sizeBytes its size
 * @param indexed   whether its content is in the session's search index; never for an image, which goes to the
 *                  model with the next message instead
 * @param chunks    its searchable chunks in the session's vector store; 0 for a file that is not indexed
 */
public record AttachedFile(String fileId, String name, String mediaType, long sizeBytes, boolean indexed,
                           long chunks) {

    /** The attachment with its chunks from {@code chunksByFile}, the attached file's id → its chunks. */
    public static AttachedFile of(SessionAttachment attachment, Map<String, Long> chunksByFile) {
        return new AttachedFile(attachment.id().orElse(null), attachment.name(), attachment.mediaType().orElse(null),
                attachment.sizeBytes(), attachment.indexed() && !attachment.isImage(),
                attachment.id().map(chunksByFile::get).orElse(0L));
    }
}
