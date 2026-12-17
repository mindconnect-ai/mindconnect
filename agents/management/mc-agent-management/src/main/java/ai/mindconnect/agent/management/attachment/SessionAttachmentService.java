package ai.mindconnect.agent.management.attachment;

import java.io.IOException;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.filestore.domain.FileId;
import ai.mindconnect.filestore.domain.StoredFile;

/**
 * The files attached to a chat session, for every client alike: attaching a stored file copies it into the
 * session's own directory and switches on the tools that reach it, and, where the caller chooses
 * {@link Indexing#SEARCH_INDEX}, ingests a document into the session's vector store; detaching takes that away again.
 * Every call names its session and works for whoever the current work runs for. {@link SessionAttachmentPlugin}
 * offers it where the runtime has a file store; vector stores are optional, without them a document is attached but
 * not indexed.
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
     * Whether an attached document goes into the session's search index as well. Without it the agent reads the
     * file with the file and document tools, and no embedding model is asked; an image is never indexed. An agent
     * says it for the uploads to its chats in its metadata under {@link #METADATA_KEY}: {@link #SEARCH_INDEX}, or
     * nothing for {@link #NONE}.
     */
    enum Indexing {
        /** As the session's agent says ({@link #ofAgent}); {@link #NONE} for a session whose agent is gone. */
        AS_AGENT,
        /** Attached only: the agent reads it by its path. */
        NONE,
        /**
         * Ingested into the session's vector store too, so {@code vector_search} finds passages in it: the way into
         * a large file. Where the ingestion fails the file stays attached as with {@link #NONE}, and the result says
         * why it is not in the index.
         */
        SEARCH_INDEX;

        /** The key in an agent's metadata of the indexing of uploads to its chats. */
        public static final String METADATA_KEY = "uploadIndexing";

        /** The indexing an agent's metadata names for the uploads to its chats; {@link #NONE} where it names none. */
        public static Indexing ofAgent(Map<String, ?> agentMetadata) {
            return agentMetadata != null && SEARCH_INDEX.name().equals(agentMetadata.get(METADATA_KEY))
                    ? SEARCH_INDEX : NONE;
        }

        /** {@code agentMetadata} with this as the indexing of uploads, every other entry kept; none for {@link #NONE}. */
        public Map<String, Object> writeTo(Map<String, ?> agentMetadata) {
            Map<String, Object> written = agentMetadata == null ? new HashMap<>() : new HashMap<>(agentMetadata);
            if (this == SEARCH_INDEX) {
                written.put(METADATA_KEY, name());
            } else {
                written.remove(METADATA_KEY);
            }
            return written;
        }
    }

    /**
     * Stores the content as the current user's file and attaches it ({@link #attach}): an upload of the chat and
     * of the REST API alike.
     *
     * @throws ai.mindconnect.common.NotFoundException if there is no such session
     */
    AttachResult upload(SessionId sessionId, String name, String contentType, InputStream content, Indexing indexing)
            throws IOException;

    /**
     * Attaches a stored file the current user may read: attaching puts its content in front of their model. A
     * failure comes back as the result and is logged.
     *
     * @return empty for a file that does not exist or the current user may not read
     * @throws ai.mindconnect.common.NotFoundException if there is no such session
     */
    Optional<AttachResult> attach(SessionId sessionId, FileId fileId, Indexing indexing);

    /**
     * Detaches the file of that name. The chunks of a stored file stay in the index for the other chats and stores
     * that list it; the original in the file store is untouched.
     *
     * @throws ai.mindconnect.common.NotFoundException if there is no such session
     */
    void detach(SessionId sessionId, String name);

    /**
     * The searchable chunks of the session's indexed files, by the attached file's id; empty when none is indexed.
     *
     * @throws ai.mindconnect.common.NotFoundException if there is no such session
     */
    Map<String, Long> getIndexedChunks(SessionId sessionId);

    /**
     * A stored file the session refers to, as an attachment or in a message.
     *
     * @return empty for a file the session does not refer to or that is gone
     * @throws ai.mindconnect.common.NotFoundException if there is no such session
     */
    Optional<StoredFile> findFile(SessionId sessionId, FileId fileId);

    /**
     * The content of a stored file the session refers to ({@link #findFile}); the caller closes it.
     *
     * @throws java.nio.file.NoSuchFileException for a file the session does not refer to or that is gone
     * @throws ai.mindconnect.common.NotFoundException          if there is no such session
     */
    InputStream getContent(SessionId sessionId, FileId fileId) throws IOException;
}
