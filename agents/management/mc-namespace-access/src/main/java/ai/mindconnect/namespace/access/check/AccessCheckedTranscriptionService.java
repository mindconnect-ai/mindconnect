package ai.mindconnect.namespace.access.check;

import java.io.IOException;
import java.time.Duration;
import java.util.Optional;
import java.util.function.ObjLongConsumer;

import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessDeniedException;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.port.in.AccessGuard;
import ai.mindconnect.agent.plugin.llm.transcription.Transcription;
import ai.mindconnect.agent.plugin.llm.transcription.TranscriptionEvent;
import ai.mindconnect.agent.plugin.llm.transcription.TranscriptionService;
import ai.mindconnect.agent.plugin.llm.transcription.TranscriptionSubmission;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.channel.Subscription;

/**
 * Transcription jobs as whoever the current work runs for may reach them: submitting needs
 * {@link AccessAction#USE} on the speech-to-text config, else {@link AccessDeniedException}; a job is read and
 * listened to by its requester and the system, and by anyone where it has no requester. Anyone else's job does not
 * exist to them: an id is a name, not a permission. The access plugin decorates the registry's transcription
 * service with it ({@link AccessCheck}).
 */
final class AccessCheckedTranscriptionService implements TranscriptionService {

    private final TranscriptionService transcriptionService;
    private final AccessGuard guard;
    private final ScopeSupplier scope;

    AccessCheckedTranscriptionService(TranscriptionService transcriptionService, AccessGuard guard,
                                      ScopeSupplier scope) {
        this.transcriptionService = transcriptionService;
        this.guard = guard;
        this.scope = scope;
    }

    @Override
    public Transcription submit(TranscriptionSubmission submission) throws IOException {
        guard.require(AccessAction.USE, AccessResource.LlmConfig.of(submission.configNameOrDefault()));
        return transcriptionService.submit(submission);
    }

    @Override
    public Optional<Transcription> findTranscription(String id, Duration wait) {
        return transcriptionService.findTranscription(id, wait).filter(this::reads);
    }

    @Override
    public Optional<Subscription> listen(String id, long afterSeq, ObjLongConsumer<TranscriptionEvent> listener) {
        if (transcriptionService.findTranscription(id, Duration.ZERO).filter(this::reads).isEmpty()) {
            return Optional.empty();
        }
        return transcriptionService.listen(id, afterSeq, listener);
    }

    private boolean reads(Transcription transcription) {
        Scope current = scope.get();
        return current.isSystem() || transcription.requester().map(requester -> requester.equals(current.user()))
                .orElse(true);
    }
}
