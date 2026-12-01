package ai.mindconnect.agent.protocol.runtime;

import ai.mindconnect.agent.SessionId;

/**
 * Attaches an already-stored file to a session; supplied by the composition
 * root, so the backend neither knows nor cares how "attaching" works. OpenAI
 * puts the document in context, the runtime ingests it for retrieval: same
 * {@code Document(FileId)} item, two strategies.
 */
public interface FileAttacher {

    /** Attaches {@code file} to {@code sessionId}; returns a human-readable status. */
    String attach(SessionId sessionId, ai.mindconnect.filestore.domain.StoredFile file);
}
