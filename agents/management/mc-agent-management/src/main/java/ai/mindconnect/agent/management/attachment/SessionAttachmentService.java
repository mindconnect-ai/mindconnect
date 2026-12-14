package ai.mindconnect.agent.management.attachment;

import java.io.IOException;
import java.io.InputStream;
import java.util.Map;
import java.util.Optional;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.filestore.domain.FileId;
import ai.mindconnect.filestore.domain.StoredFile;

/**
 * The files attached to a chat session, for every client alike: attaching a stored file copies it into the
 * session's own directory, ingests it into the session's vector store and switches on the tools that reach it;
 * detaching takes that away again. Every call names its session and works for whoever the current work runs for.
 * {@link SessionAttachmentPlugin} offers it where the runtime has a file store; vector stores are optional, without
 * them attaching a document reports a failed {@link AttachResult}.
 *
 * <p>A file the session refers to, as an attachment or in a message, may be read by whoever may read the session,
 * whoever owns the file; a file it does not refer to is not reached this way. Who may attach to which session is
 * decided by the access plugin, where one is installed: attaching and detaching need {@code WRITE} on the session,
 * reading what it holds {@code READ}.
 */
public interface SessionAttachmentService {

    /** How an attach went: the file, the store it went into where it was indexed, and a line for the user. */
    record AttachResult(StoredFile file, String store, boolean success, String message) {}

    /**
     * Stores the content as the current user's file and attaches it ({@link #attach}): an upload of the chat and
     * of the REST API alike.
     *
     * @throws IllegalArgumentException if there is no such session
     */
    AttachResult upload(SessionId sessionId, String name, String contentType, InputStream content) throws IOException;

    /**
     * Attaches a stored file the current user may read: attaching puts its content in front of their model. A
     * failure comes back as the result and is logged.
     *
     * @return empty for a file that does not exist or the current user may not read
     * @throws IllegalArgumentException if there is no such session
     */
    Optional<AttachResult> attach(SessionId sessionId, FileId fileId);

    /**
     * Detaches the file of that name. The chunks of a stored file stay in the index for the other chats and stores
     * that list it; the original in the file store is untouched.
     *
     * @throws IllegalArgumentException if there is no such session
     */
    void detach(SessionId sessionId, String name);

    /**
     * The searchable chunks of the session's indexed files, by the attached file's id; empty when none is indexed.
     *
     * @throws IllegalArgumentException if there is no such session
     */
    Map<String, Long> getIndexedChunks(SessionId sessionId);

    /**
     * A stored file the session refers to, as an attachment or in a message.
     *
     * @return empty for a file the session does not refer to or that is gone
     * @throws IllegalArgumentException if there is no such session
     */
    Optional<StoredFile> findFile(SessionId sessionId, FileId fileId);

    /**
     * The content of a stored file the session refers to ({@link #findFile}); the caller closes it.
     *
     * @throws java.nio.file.NoSuchFileException for a file the session does not refer to or that is gone
     * @throws IllegalArgumentException          if there is no such session
     */
    InputStream getContent(SessionId sessionId, FileId fileId) throws IOException;
}
