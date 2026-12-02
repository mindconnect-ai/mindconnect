package ai.mindconnect.agentrest.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.TurnFailure;
import ai.mindconnect.agent.session.domain.SessionEvent;
import ai.mindconnect.agent.session.domain.SessionStreamEvent;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnId;
import ai.mindconnect.agent.session.domain.TurnStatus;
import ai.mindconnect.agent.session.port.in.SessionEventListener;
import ai.mindconnect.agent.session.port.in.TurnFollow;
import ai.mindconnect.agent.session.port.in.TurnService;
import ai.mindconnect.agentrest.stream.TurnFrame;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * The stream of the call that started a turn ends with exactly one closing frame: a cancelled turn
 * with a {@code done} frame whose reason is {@code CANCELLED}, a failed one with the error the end of
 * the stream writes and no frame before it; a turn that waits for an answer ends it at once, told
 * as asked.
 */
class TurnFrameStreamTest {

    private static final SessionId SESSION = SessionId.of("s1");
    private static final TurnId TURN = TurnId.of("t1");

    private final AtomicReference<SessionEventListener> listener = new AtomicReference<>();
    private final List<TurnFrame> frames = new ArrayList<>();
    private final List<String> ends = new ArrayList<>();
    private final List<TurnId> asked = new ArrayList<>();
    private final TurnService turns = mock(TurnService.class);

    private final TurnFrameStream.Sink sink = new TurnFrameStream.Sink() {
        @Override
        public void frame(TurnFrame frame) {
            frames.add(frame);
        }

        @Override
        public void asked(TurnId turnId) {
            asked.add(turnId);
        }

        @Override
        public void ended(String error) {
            ends.add(error == null ? "ended" : "error: " + error);
        }
    };

    /** The follow the turn service hands out: the test tells what the turn says and when it stands still. */
    private final CompletableFuture<Turn> standstill = new CompletableFuture<>();

    private ai.mindconnect.agent.session.port.in.Subscription streamFollowingTheTurn() {
        when(turns.follow(eq(TURN), any())).thenAnswer(call -> {
            listener.set(call.getArgument(1));
            return new TurnFollow() {
                @Override
                public Turn turn() {
                    return stood(TurnStatus.RUNNING, Optional.empty());
                }

                @Override
                public CompletableFuture<Turn> standstill() {
                    return standstill;
                }

                @Override
                public CompletableFuture<Turn> end() {
                    return new CompletableFuture<>();
                }

                @Override
                public void close() {
                    listener.set(null);
                }
            };
        });
        PluginRegistry registry = new DefaultPluginRegistry();
        registry.provide(TurnService.class, () -> turns);
        return new TurnFrameStream(registry).stream(TURN, sink);
    }

    /** The turn says this, and stands still as it says. */
    private void stops(SessionStreamEvent stop, TurnStatus status, Optional<TurnFailure> failure) {
        listener.get().onEvent(SessionEvent.of(SESSION, Optional.of(TURN), Optional.empty(), stop));
        standstill.complete(stood(status, failure));
    }

    private static Turn stood(TurnStatus status, Optional<TurnFailure> failure) {
        return new Turn(TURN, Optional.empty(), SESSION, null, status, List.of(), Optional.empty(), failure);
    }

    @Test
    void a_turn_that_waits_for_an_answer_ends_the_stream_as_asked() {
        streamFollowingTheTurn();
        stops(new SessionStreamEvent.Waiting(), TurnStatus.INTERRUPTED, Optional.empty());

        assertThat(asked).containsExactly(TURN);
        assertThat(ends).containsExactly("ended");
    }

    @Test
    void a_cancelled_turn_closes_the_stream_with_one_done_frame_whose_reason_is_cancelled() {
        streamFollowingTheTurn();
        stops(new SessionStreamEvent.Cancelled("The turn was cancelled"), TurnStatus.CANCELLED, Optional.empty());

        assertThat(frames).extracting(TurnFrame::type, TurnFrame::reason).containsExactly(
                org.assertj.core.groups.Tuple.tuple("done", "CANCELLED"));
        assertThat(ends).containsExactly("ended");
    }

    @Test
    void a_failed_turn_closes_the_stream_with_its_error_alone() {
        streamFollowingTheTurn();
        TurnFailure failure = new TurnFailure(TurnFailure.Kind.OTHER, "The model broke off");
        stops(new SessionStreamEvent.Failed(failure), TurnStatus.FAILED, Optional.of(failure));

        assertThat(frames).isEmpty();
        assertThat(ends).containsExactly("error: The model broke off");
    }

    @Test
    void a_stream_let_go_of_before_its_turn_ends_stops_following_it_and_tells_no_end() {
        ai.mindconnect.agent.session.port.in.Subscription following = streamFollowingTheTurn();

        following.close();

        assertThat(listener.get()).as("the turn's events are heard no more").isNull();
        assertThat(standstill).isCancelled();
        assertThat(ends).isEmpty();
    }
}
