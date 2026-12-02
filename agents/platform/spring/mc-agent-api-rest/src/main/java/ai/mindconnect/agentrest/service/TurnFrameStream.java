package ai.mindconnect.agentrest.service;

import java.util.Optional;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.Supplier;

import ai.mindconnect.agentrest.stream.SessionStreamFrame;
import ai.mindconnect.agentrest.stream.StreamAttachment;
import ai.mindconnect.agentrest.stream.TurnFrame;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.TurnFailure;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnId;
import ai.mindconnect.agent.session.domain.TurnStatus;
import ai.mindconnect.agent.session.port.in.SubscribedStarter;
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
     * Streams the turn that {@code start} sets going, to its first standstill: its end, or a question
     * it waits on — once answered, the turn goes on on the session's stream.
     *
     * @param start submits the turn and names it; empty when it set nothing going
     * @return lets go of the turn before its standstill, for a client that went away: the turn runs on,
     *         {@code sink} hears nothing more, its end included
     */
    public Subscription stream(SessionId sessionId, Supplier<Optional<TurnId>> start, Sink sink) {
        AtomicReference<TurnId> own = new AtomicReference<>();
        // Followed before the turn goes on, and from now: a turn that is continued has said things
        // before, and those were streamed to whoever asked then.
        Optional<CompletableFuture<Turn>> stopped = new SubscribedStarter(registry.get(SessionService.class),
                registry.get(TurnService.class)).follow(sessionId,
                // A failed turn is told by how its stream ends (Sink.ended with the error, which writes the
                // one error frame); a cancelled one closes with its done frame, as a turn that came to its end.
                event -> new TurnEventViewMapper(own.get()).view(event)
                        .filter(view -> !(view instanceof TurnEventView.Failed))
                        .map(TurnFrame::from).ifPresent(sink::frame),
                () -> {
                    Optional<TurnId> started = start.get();
                    started.ifPresent(own::set);
                    return started;
                });
        stopped.ifPresent(standstill -> standstill.whenComplete((turn, failure) -> {
            if (failure instanceof CancellationException) {
                return;     // let go of: nobody reads the stream any more
            }
            if (failure != null) {
                sink.ended(failure.getMessage());
            } else if (turn.waitsForAnswer()) {
                sink.asked(turn.id());
                sink.ended(null);
            } else {
                // A cancelled turn ends as one that came to its end: no failure, what was asked for.
                sink.ended(turn.status() == TurnStatus.FAILED
                        ? turn.failure().map(TurnFailure::message).orElse("The turn failed") : null);
            }
        }));
        return stopped.<Subscription>map(standstill -> () -> standstill.cancel(false)).orElse(() -> { });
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
