package ai.mindconnect.agentrest.service;

import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.Function;

import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agentrest.stream.SessionStreamFrame;
import ai.mindconnect.agentrest.stream.StreamAttachment;
import ai.mindconnect.agentrest.stream.TurnFrame;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.TurnFailure;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnDelta;
import ai.mindconnect.agent.session.domain.TurnEvent;
import ai.mindconnect.agent.session.domain.TurnStatus;
import ai.mindconnect.agent.session.port.in.Subscription;
import ai.mindconnect.agent.session.port.in.TurnListener;
import ai.mindconnect.agent.session.service.SessionEventHub;
import ai.mindconnect.agent.session.view.TurnEventView;
import ai.mindconnect.agent.session.view.TurnEventViewMapper;
import org.springframework.stereotype.Service;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.agent.session.port.in.TurnService;

/**
 * A turn of the runtime as the frames a client of the REST API streams: to
 * the caller that started it, and from the stream the engine keeps of the
 * session to a client attached to the session.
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
     * Streams the turn to its first standstill: its end, or a question it waits on — once answered,
     * the turn goes on on the session's stream. Heard from its beginning, or from the standstill
     * it last left: what it said before that was streamed to whoever asked then. The standstill is
     * told after everything the turn said up to it, so the stream ends there complete. A turn that
     * another process runs says nothing here, its standstill included.
     *
     * @return lets go of the turn before its standstill, for a client that went away: the turn runs on,
     *         {@code sink} hears nothing more, its end included
     */
    public Subscription stream(TurnId turnId, Sink sink) {
        // A failed turn is told by how its stream ends (Sink.ended with the error, which writes the
        // one error frame); a cancelled one closes with its done frame, as a turn that came to its end.
        TurnEventViewMapper mapper = new TurnEventViewMapper(turnId);
        AtomicBoolean stood = new AtomicBoolean();
        // Closed at the standstill by the listener, which may be told it before the place is handed out.
        CompletableFuture<Subscription> place = new CompletableFuture<>();
        place.complete(registry.get(TurnService.class).follow(turnId, new TurnListener() {
            @Override
            public void event(TurnEvent event) {
                if (!stood.get()) {
                    mapper.view(event)
                            .filter(view -> !(view instanceof TurnEventView.Failed))
                            .map(TurnFrame::from).ifPresent(sink::frame);
                }
            }

            @Override
            public void delta(TurnDelta delta) {
                if (!stood.get()) {
                    sink.frame(TurnFrame.from(mapper.view(delta)));
                }
            }

            @Override
            public void waiting(Turn turn) {
                if (stood.compareAndSet(false, true)) {
                    place.thenAccept(Subscription::close);
                    sink.asked(turn.id());
                    sink.ended(null);
                }
            }

            @Override
            public void ended(Turn turn) {
                if (stood.compareAndSet(false, true)) {
                    place.thenAccept(Subscription::close);
                    // A cancelled turn ends as one that came to its end: no failure, what was asked for.
                    sink.ended(turn.status() == TurnStatus.FAILED
                            ? turn.failure().map(TurnFailure::message).orElse("The turn failed") : null);
                }
            }
        }));
        return () -> {
            stood.set(true);
            place.join().close();
        };
    }

    /**
     * The session's stream from after {@code afterSeq} on: what the engine
     * still keeps of it is replayed, then it goes on live, across turns. The
     * numbers are the engine's, so a client sees them with gaps: not every
     * event is a frame.
     *
     * @param deltas whether the pieces of a message are framed while the model writes it; nothing
     *               else about the stream depends on it
     */
    public StreamAttachment attach(SessionId sessionId, long afterSeq, boolean deltas,
                                   Consumer<SessionStreamFrame> consumer) {
        SessionEventHub sessionEventHub = registry.get(SessionEventHub.class);
        long firstBuffered = sessionEventHub.earliestBufferedSeq(sessionId);
        long latest = sessionEventHub.lastSeq(sessionId);
        String liveTurnId = registry.get(TurnService.class).unfinishedTurn(sessionId).map(turn -> turn.id().value()).orElse(null);
        Subscription attached = sessionEventHub.replay(sessionId, afterSeq,
                numbered -> framed(numbered, mapper -> mapper.view(numbered.told()).map(TurnFrame::from), consumer),
                numbered -> {
                    if (deltas) {
                        framed(numbered, mapper -> Optional.of(TurnFrame.from(mapper.view(numbered.told()))), consumer);
                    }
                });
        return new StreamAttachment(attached, liveTurnId, firstBuffered, latest);
    }

    /** What is told as a frame of the session's stream, under the submitted turn it runs under; nothing of no turn. */
    private static void framed(SessionEventHub.Numbered<?> numbered,
                               Function<TurnEventViewMapper, Optional<TurnFrame>> frame,
                               Consumer<SessionStreamFrame> consumer) {
        TurnId turnId = numbered.submittedTurn();
        if (turnId != null) {
            frame.apply(new TurnEventViewMapper(turnId)).ifPresent(told ->
                    consumer.accept(new SessionStreamFrame(numbered.seq(), turnId.value(), 1, told)));
        }
    }
}
