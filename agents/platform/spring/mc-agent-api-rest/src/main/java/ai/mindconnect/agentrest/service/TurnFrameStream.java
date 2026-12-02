package ai.mindconnect.agentrest.service;

import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.function.Supplier;

import ai.mindconnect.agentrest.stream.SessionStreamFrame;
import ai.mindconnect.agentrest.stream.StreamAttachment;
import ai.mindconnect.agentrest.stream.TurnFrame;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.session.domain.EventType;
import ai.mindconnect.agent.session.domain.TurnId;
import ai.mindconnect.agent.session.port.in.Subscription;
import ai.mindconnect.agent.session.service.SessionEventHub;
import ai.mindconnect.agent.session.view.TurnEventView;
import ai.mindconnect.agent.session.view.TurnEventViewMapper;
import org.springframework.stereotype.Service;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.agent.session.port.in.SessionService;
import ai.mindconnect.agent.session.port.in.TurnService;

/**
 * A turn of the runtime as the frames a client of the REST API streams: to
 * the caller that started or continued it, and from the stream the engine
 * keeps of the session to a client that reattaches.
 */
@Service
public class TurnFrameStream {

    /** Where the stream of one turn goes. */
    public interface Sink {

        void frame(TurnFrame frame);

        /** The turn has to ask before it can go on. */
        void asked(TurnId turnId);

        /** @param error why the turn ended without the loop ending it; {@code null} for every other end of the stream */
        void ended(String error);
    }

    private final PluginRegistry registry;

    public TurnFrameStream(PluginRegistry registry) {
        this.registry = registry;
    }

    /**
     * Streams the turn that {@code start} submits or continues, to its end.
     *
     * @param start      submits or resumes the turn; empty when there was nothing to continue
     * @param untilAsked whether the stream ends when the turn has to ask — for a caller that is answered
     *                   with a stream of its own for every answer it gives
     * @return whether a turn was started
     */
    public boolean stream(SessionId sessionId, Supplier<Optional<TurnId>> start, boolean untilAsked, Sink sink) {
        CompletableFuture<TurnId> turn = new CompletableFuture<>();
        CompletableFuture<Void> over = new CompletableFuture<>();
        // Followed before the turn goes on, and from now: a turn that is continued has said things
        // before, and those were streamed to whoever asked then.
        Subscription following = registry.get(SessionService.class).subscribeIncludingChildSessions(sessionId, event -> {
            TurnId turnId = turn.join();
            if (over.isDone() || turnId == null) {
                return;
            }
            // A failed turn is told by how its stream ends (Sink.ended with the error, which writes the
            // one error frame); a cancelled one closes with its done frame, as a turn that came to its end.
            new TurnEventViewMapper(turnId).view(event)
                    .filter(view -> !(view instanceof TurnEventView.Failed))
                    .map(TurnFrame::from).ifPresent(sink::frame);
            if (event.is(EventType.WAITING)) {
                sink.asked(event.turnId().orElseThrow());
                if (untilAsked && over.complete(null)) {
                    sink.ended(null);
                }
            } else if (event.turnId().filter(turnId::equals).isPresent()
                    && (event.is(EventType.DONE) || event.is(EventType.CANCELLED))) {
                // A cancelled turn ends as one that came to its end: no failure, what was asked for.
                if (over.complete(null)) {
                    sink.ended(null);
                }
            } else if (event.turnId().filter(turnId::equals).isPresent() && event.is(EventType.FAILED)) {
                if (over.complete(null)) {
                    sink.ended(event.as(EventType.FAILED).orElseThrow().message());
                }
            }
        });
        over.whenComplete((done, failure) -> following.close());
        Optional<TurnId> started;
        try {
            started = start.get();
        } catch (RuntimeException e) {
            turn.complete(null);
            over.complete(null);
            throw e;
        }
        turn.complete(started.orElse(null));
        if (started.isEmpty()) {
            over.complete(null);
        }
        return started.isPresent();
    }

    /**
     * The session's stream from after {@code afterSeq} on: what the engine
     * still keeps of it is replayed, then it goes on live, across turns. The
     * numbers are the engine's, so a client sees them with gaps: not every
     * event is a frame.
     */
    public StreamAttachment attach(SessionId sessionId, long afterSeq, Consumer<SessionStreamFrame> consumer) {
        SessionEventHub sessionEventHub = registry.get(SessionEventHub.class);
        long firstBuffered = sessionEventHub.earliestBufferedSeq(sessionId);
        long latest = sessionEventHub.lastSeq(sessionId);
        String liveTurnId = registry.get(TurnService.class).unfinishedTurn(sessionId).map(turn -> turn.id().value()).orElse(null);
        Subscription attached = sessionEventHub.replay(sessionId, afterSeq, numbered -> {
            TurnId turnId = numbered.submittedTurn();
            if (turnId != null) {
                new TurnEventViewMapper(turnId).view(numbered.event()).map(TurnFrame::from).ifPresent(frame ->
                        consumer.accept(new SessionStreamFrame(numbered.seq(), turnId.value(), 1, frame)));
            }
        });
        return new StreamAttachment(attached, liveTurnId, firstBuffered, latest);
    }
}
