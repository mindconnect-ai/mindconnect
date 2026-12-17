package ai.mindconnect.agent.api.rest.controller;

import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.Function;

import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.api.service.stream.StreamFrame;
import ai.mindconnect.agent.api.service.stream.TurnFrame;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnEvent;
import ai.mindconnect.agent.session.port.in.Subscription;
import ai.mindconnect.agent.session.port.in.TurnListener;
import ai.mindconnect.agent.session.service.SessionEventHub;
import ai.mindconnect.agent.session.view.TurnEventViewMapper;
import org.springframework.stereotype.Service;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.agent.session.port.in.SessionHandle;

/**
 * A turn of the runtime as the frames a client of the REST API streams: to
 * the caller that started it, and to a client attached to the session. Both read the engine's hub of the
 * session, so an event carries the same number on both streams and a caller whose turn stream broke goes on
 * on the session stream after the last number it saw. The session's handle names the turn that runs; the replay
 * of what was told before comes from the hub, which a handle does not offer.
 */
@Service
public class TurnFrameStream {

    /** Where the stream of one turn goes. */
    public interface Sink {

        /** An event of the turn, with its number on the session's stream. */
        void frame(long sequence, TurnId turnId, TurnFrame frame);

        /** The turn has to ask before it can go on. */
        void asked(TurnId turnId);

        /** The stream is over: the turn ended — a failed one after its {@code error} frame — or asked. */
        void ended();
    }

    private final PluginRegistry registry;

    public TurnFrameStream(PluginRegistry registry) {
        this.registry = registry;
    }

    /**
     * Streams the turn {@code starting} sets going to its first standstill: its end, or a question it
     * waits on — once answered, the turn goes on on the session's stream. The stream is in place before the turn
     * runs, so it is complete; the standstill is told after everything the turn said up to it. A turn that another
     * process runs says nothing here, its standstill included.
     *
     * @param starting sets the turn going with the listener it is given, which only learns the turn's id
     * @return lets go of the turn before its standstill, for a client that went away: the turn runs on,
     *         {@code sink} hears nothing more, its end included
     */
    public Subscription stream(SessionId sessionId, Consumer<TurnListener> starting, Sink sink) {
        SessionEventHub hub = registry.get(SessionEventHub.class);
        StreamedTurn streamed = new StreamedTurn(hub, sessionId, hub.lastSeq(sessionId), sink);
        try {
            starting.accept(streamed);
        } catch (RuntimeException refused) {
            streamed.close();
            throw refused;
        }
        return streamed;
    }

    /**
     * One turn on its way to a sink, from the hub after the number the session's stream had before the turn was set
     * going, until it stands still or whoever reads the sink has left. Its standstill is read from the turn's stop
     * events as a turn's own listener reads it.
     */
    private static final class StreamedTurn implements TurnListener, Subscription {

        private final SessionEventHub hub;
        private final SessionId sessionId;
        private final long after;
        private final Sink sink;
        private final AtomicBoolean stood = new AtomicBoolean();
        private volatile Subscription onHub = () -> { };

        StreamedTurn(SessionEventHub hub, SessionId sessionId, long after, Sink sink) {
            this.hub = hub;
            this.sessionId = sessionId;
            this.after = after;
            this.sink = sink;
        }

        @Override
        public void onListening(TurnId turnId, Subscription place) {
            place.close();
            if (stood.get()) return;
            TurnEventViewMapper mapper = new TurnEventViewMapper(turnId);
            onHub = hub.replay(sessionId, after, numbered -> {
                if (!turnId.equals(numbered.submittedTurn()) || stood.get()) return;
                mapper.view(numbered.told()).map(TurnFrame::from)
                        .ifPresent(frame -> sink.frame(numbered.seq(), turnId, frame));
                standsStill(turnId, numbered.told());
            }, numbered -> {
                if (turnId.equals(numbered.submittedTurn()) && !stood.get()) {
                    sink.frame(numbered.seq(), turnId, TurnFrame.from(mapper.view(numbered.told())));
                }
            });
            if (stood.get()) onHub.close();
        }

        @Override
        public void onEvent(TurnEvent event) {
        }

        /** The turn waits for an answer or has ended, as {@code stop} tells it. */
        private void standsStill(TurnId turnId, TurnEvent stop) {
            for (Turn stopped : stop.stoppedTurns()) {
                if (!stopped.id().equals(turnId)) continue;
                boolean ended = stop.endsTurn() && stop.turnId().filter(turnId::equals).isPresent();
                if ((stopped.waitsForAnswer() || ended) && stood.compareAndSet(false, true)) {
                    onHub.close();
                    if (stopped.waitsForAnswer()) sink.asked(turnId);
                    sink.ended();
                }
                return;
            }
        }

        @Override
        public void close() {
            stood.set(true);
            onHub.close();
        }
    }

    /**
     * The session's stream from after {@code lastSequence} on: what the engine
     * still keeps of it is replayed, then it goes on live, across turns. The
     * numbers are the engine's, so a client sees them with gaps: not every
     * event is a frame.
     *
     * @param deltas whether the pieces of a message are framed while the model writes it; nothing
     *               else about the stream depends on it
     */
    public StreamAttachment attach(SessionHandle session, long lastSequence, boolean deltas,
                                   Consumer<StreamFrame> consumer) {
        SessionId sessionId = session.sessionId();
        SessionEventHub sessionEventHub = registry.get(SessionEventHub.class);
        long firstBuffered = sessionEventHub.earliestBufferedSeq(sessionId);
        long latest = sessionEventHub.lastSeq(sessionId);
        String liveTurnId = session.findUnfinishedTurn().map(turn -> turn.turnId().value()).orElse(null);
        Subscription attached = sessionEventHub.replay(sessionId, lastSequence,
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
                               Consumer<StreamFrame> consumer) {
        TurnId turnId = numbered.submittedTurn();
        if (turnId != null) {
            frame.apply(new TurnEventViewMapper(turnId)).ifPresent(told ->
                    consumer.accept(new StreamFrame(numbered.seq(), turnId.value(), told)));
        }
    }
}
