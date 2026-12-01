package ai.mindconnect.agentrest.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.TurnFailure;
import ai.mindconnect.agent.session.domain.SessionEvent;
import ai.mindconnect.agent.session.domain.SessionStreamEvent;
import ai.mindconnect.agent.session.domain.TurnId;
import ai.mindconnect.agent.session.port.in.SessionEventListener;
import ai.mindconnect.agent.session.port.in.SessionService;
import ai.mindconnect.agentrest.stream.TurnFrame;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * The stream of the call that started a turn ends with exactly one closing frame: a cancelled turn
 * with a {@code done} frame whose reason is {@code CANCELLED}, a failed one with the error the end of
 * the stream writes and no frame before it.
 */
class TurnFrameStreamTest {

    private static final SessionId SESSION = SessionId.of("s1");
    private static final TurnId TURN = TurnId.of("t1");

    private final AtomicReference<SessionEventListener> listener = new AtomicReference<>();
    private final List<TurnFrame> frames = new ArrayList<>();
    private final List<String> ends = new ArrayList<>();

    private final TurnFrameStream.Sink sink = new TurnFrameStream.Sink() {
        @Override
        public void frame(TurnFrame frame) {
            frames.add(frame);
        }

        @Override
        public void asked(TurnId turnId) {
        }

        @Override
        public void ended(String error) {
            ends.add(error == null ? "ended" : "error: " + error);
        }
    };

    private TurnFrameStream streamFollowingTheTurn() {
        SessionService sessions = mock(SessionService.class);
        when(sessions.subscribeIncludingChildSessions(eq(SESSION), any())).thenAnswer(call -> {
            listener.set(call.getArgument(1));
            return (ai.mindconnect.agent.session.port.in.Subscription) () -> { };
        });
        PluginRegistry registry = new DefaultPluginRegistry();
        registry.provide(SessionService.class, () -> sessions);
        TurnFrameStream stream = new TurnFrameStream(registry);
        stream.stream(SESSION, () -> Optional.of(TURN), false, sink);
        return stream;
    }

    @Test
    void a_cancelled_turn_closes_the_stream_with_one_done_frame_whose_reason_is_cancelled() {
        streamFollowingTheTurn();

        listener.get().onEvent(SessionEvent.of(SESSION, Optional.of(TURN), Optional.empty(),
                new SessionStreamEvent.Cancelled("The turn was cancelled")));

        assertThat(frames).extracting(TurnFrame::type, TurnFrame::reason).containsExactly(
                org.assertj.core.groups.Tuple.tuple("done", "CANCELLED"));
        assertThat(ends).containsExactly("ended");
    }

    @Test
    void a_failed_turn_closes_the_stream_with_its_error_alone() {
        streamFollowingTheTurn();

        listener.get().onEvent(SessionEvent.of(SESSION, Optional.of(TURN), Optional.empty(),
                new SessionStreamEvent.Failed(new TurnFailure(TurnFailure.Kind.OTHER, "The model broke off"))));

        assertThat(frames).isEmpty();
        assertThat(ends).containsExactly("error: The model broke off");
    }
}
