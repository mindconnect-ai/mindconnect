package ai.mindconnect.agent.api.rest.controller;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.StreamEvent;
import ai.mindconnect.agent.loop.domain.TurnFailure;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnStreamEvent;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.session.adapter.memory.InMemorySessionMessageRepository;
import ai.mindconnect.agent.session.adapter.memory.InMemorySessionRepository;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionStreamEvent;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnEvent;
import ai.mindconnect.agent.session.domain.TurnStatus;
import ai.mindconnect.agent.session.port.in.Subscription;
import ai.mindconnect.agent.session.service.DefaultSessionStore;
import ai.mindconnect.agent.session.service.SessionEventHub;
import ai.mindconnect.agent.api.service.stream.TurnFrame;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * The stream of the call that started a turn carries the numbers the session's stream gives the same events, and
 * ends with exactly one closing frame: a cancelled turn with a {@code done} frame whose status is {@code cancelled},
 * a failed one with its {@code error} frame; a turn that waits for an answer ends it at once, told as asked. What
 * another turn of the session says is not on it.
 */
class TurnFrameStreamTest {

    private static final ScopeSupplier SCOPE = ScopeSupplier.withHome(new Namespace("test"));
    private static final Session SESSION = new Session(SessionId.of("s1"), UserId.of("ada"), Optional.empty(), null,
            Map.of(), Instant.EPOCH);
    private static final TurnId TURN = TurnId.of("t1");
    private static final TurnId OTHER = TurnId.of("t0");

    private final DefaultSessionStore store = new DefaultSessionStore(new InMemorySessionRepository(SCOPE),
            new InMemorySessionMessageRepository(SCOPE, Clock.systemUTC()));
    private final SessionEventHub hub = new SessionEventHub(store, SCOPE,
            new SessionEventHub.Contributed(List::of, List::of), List::of);
    private final BlockingQueue<String> told = new LinkedBlockingQueue<>();

    private final TurnFrameStream.Sink sink = new TurnFrameStream.Sink() {
        @Override
        public void frame(long sequence, TurnId turnId, TurnFrame frame) {
            told.add(sequence + " " + turnId.value() + " " + frame.type()
                    + (frame.status() == null ? "" : " " + frame.status())
                    + (frame.error() == null ? "" : " " + frame.error() + " " + frame.code()));
        }

        @Override
        public void asked(TurnId turnId) {
            told.add("asked " + turnId.value());
        }

        @Override
        public void ended() {
            told.add("ended");
        }
    };

    /** Sets the turn going as a session does: the stream is told the turn's id before anything of it is published. */
    private Subscription streamFollowingTheTurn() {
        store.insert(SESSION);
        PluginRegistry registry = new DefaultPluginRegistry();
        registry.provide(SessionEventHub.class, () -> hub);
        return new TurnFrameStream(registry).stream(SESSION.id(),
                listener -> listener.onListening(TURN, () -> { }), sink);
    }

    private void publish(TurnId turn, StreamEvent event) {
        hub.publish(SESSION, List.of(turn), TurnEvent.of(SESSION.id(), Optional.of(turn), Optional.empty(), event));
    }

    /** The turn says this, a stop event that carries the turn as it stood. */
    private void stops(StreamEvent stop, TurnStatus status) {
        hub.publish(SESSION, List.of(TURN), TurnEvent.of(SESSION.id(), Optional.of(TURN), Optional.empty(), stop)
                .withStoppedTurns(List.of(new Turn(TURN, Optional.empty(), SESSION.id(), null, status, List.of(),
                        Optional.empty(), Optional.empty()))));
    }

    private String next() throws InterruptedException {
        return told.poll(10, TimeUnit.SECONDS);
    }

    @Test
    void the_frames_carry_the_numbers_of_the_session_stream_and_leave_out_other_turns() throws Exception {
        streamFollowingTheTurn();
        publish(OTHER, new TurnStreamEvent.AskingLlm());
        publish(TURN, new TurnStreamEvent.AskingLlm());
        stops(new SessionStreamEvent.Done(TurnStatus.COMPLETED, "Done.", Optional.empty(), Optional.empty()),
                TurnStatus.COMPLETED);

        assertThat(next()).isEqualTo("2 t1 asking_llm");
        assertThat(next()).isEqualTo("3 t1 done completed");
        assertThat(next()).isEqualTo("ended");
    }

    @Test
    void a_turn_that_waits_for_an_answer_ends_the_stream_as_asked() throws Exception {
        streamFollowingTheTurn();
        stops(new SessionStreamEvent.Waiting(), TurnStatus.INTERRUPTED);
        publish(TURN, new TurnStreamEvent.AskingLlm());

        assertThat(next()).isEqualTo("asked t1");
        assertThat(next()).isEqualTo("ended");
        assertThat(told.poll(200, TimeUnit.MILLISECONDS)).as("nothing after the standstill").isNull();
    }

    @Test
    void a_cancelled_turn_closes_the_stream_with_one_done_frame_whose_status_is_cancelled() throws Exception {
        streamFollowingTheTurn();
        stops(new SessionStreamEvent.Cancelled("The turn was cancelled"), TurnStatus.CANCELLED);

        assertThat(next()).isEqualTo("1 t1 done cancelled");
        assertThat(next()).isEqualTo("ended");
    }

    @Test
    void a_failed_turn_closes_the_stream_with_its_error_frame() throws Exception {
        streamFollowingTheTurn();
        stops(new SessionStreamEvent.Failed(new TurnFailure(TurnFailure.Kind.OTHER, "The model broke off")),
                TurnStatus.FAILED);

        assertThat(next()).isEqualTo("1 t1 error The model broke off failed");
        assertThat(next()).isEqualTo("ended");
    }

    @Test
    void a_stream_let_go_of_before_its_turn_ends_stops_following_it_and_tells_no_end() throws Exception {
        Subscription following = streamFollowingTheTurn();

        following.close();
        stops(new SessionStreamEvent.Done(TurnStatus.COMPLETED, "Done.", Optional.empty(), Optional.empty()),
                TurnStatus.COMPLETED);

        assertThat(told.poll(200, TimeUnit.MILLISECONDS)).isNull();
    }
}
