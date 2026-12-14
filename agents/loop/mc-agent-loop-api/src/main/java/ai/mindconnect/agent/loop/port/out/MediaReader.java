package ai.mindconnect.agent.loop.port.out;

import java.util.Optional;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.ContentPart.MediaSource;

/**
 * Where the content of a stored file comes from. A message keeps a file as
 * a reference, so a conversation stays small; whoever sends the message to
 * a model asks here for what the reference stands for. A host adapts its
 * file store; without one, {@link #none()} finds nothing and a model is
 * told about the file instead of being shown it. A host may let a session's
 * reader see a file the session refers to that the reader does not own.
 */
public interface MediaReader {

    /**
     * The file's content with its media type; empty for a file that is unknown here or gone.
     *
     * @param sessionId the session whose message refers to the file; {@code null} for a call outside a session
     */
    Optional<MediaSource.Inline> read(SessionId sessionId, MediaSource.FileId file);

    static MediaReader none() {
        return (sessionId, file) -> Optional.empty();
    }
}
