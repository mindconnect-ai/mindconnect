package ai.mindconnect.agent.api.service.session;

import ai.mindconnect.agent.management.attachment.SessionAttachmentService.Indexing;

/**
 * The body that attaches a file already in the file store to a chat session.
 *
 * @param fileId   the stored file's id ({@code file-…})
 * @param indexing whether the document goes into the session's search index as well; {@link Indexing#NONE} where
 *                 the body names none
 */
public record AttachFileRequest(String fileId, Indexing indexing) {

    public AttachFileRequest {
        indexing = indexing == null ? Indexing.NONE : indexing;
    }
}
