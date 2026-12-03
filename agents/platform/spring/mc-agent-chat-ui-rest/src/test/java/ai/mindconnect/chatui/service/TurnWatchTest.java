package ai.mindconnect.chatui.service;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.StreamEvent;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.session.domain.SessionStreamEvent;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnDelta;
import ai.mindconnect.agent.session.domain.TurnEvent;
import ai.mindconnect.agent.session.domain.TurnStatus;
import ai.mindconnect.agent.session.port.in.SessionListener;
import ai.mindconnect.agent.session.port.in.SessionService;
import ai.mindconnect.agent.session.port.in.Subscription;
import ai.mindconnect.agent.session.port.in.TurnListener;
import ai.mindconnect.agent.session.port.in.TurnService;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * A chat's watch draws every turn of the chat, whoever started it: one drawing per turn, from the
 * event the turn begins with through its waits to the event that ends it, and a turn that was under
 * way before the watch heard the chat is drawn late, from what is stored.
 */
class TurnWatchTest {

    private static final SessionId CHAT = SessionId.of("chat");
    private static final SessionId SUB = SessionId.of("sub");
    private static final TurnId FIRST = TurnId.of("first-turn");
    private static final TurnId SECOND = TurnId.of("second-turn");

    private final List<SessionListener> listeners = new CopyOnWriteArrayList<>();
    /** The chat's turn that has not ended, as the turn service tells it; null while the chat is idle. */
    private Turn unfinished;

    private final SessionService sessionService = (SessionService) Proxy.newProxyInstance(
            SessionService.class.getClassLoader(), new Class<?>[]{SessionService.class}, (proxy, method, args) -> {
                if (method.getName().equals("listen") && args[0].equals(CHAT)) {
                    SessionListener listener = (SessionListener) args[1];
                    listeners.add(listener);
                    return (Subscription) () -> listeners.remove(listener);
                }
                throw new UnsupportedOperationException(method.getName());
            });

    private final TurnService turnService = (TurnService) Proxy.newProxyInstance(
            TurnService.class.getClassLoader(), new Class<?>[]{TurnService.class}, (proxy, method, args) -> {
                if (method.getName().equals("unfinishedTurn") && args[0].equals(CHAT)) {
                    return Optional.ofNullable(unfinished);
                }
                throw new UnsupportedOperationException(method.getName());
            });

    /** Each drawing the watch made: the turn, whether late, and what it heard — events and pieces, in order. */
    private record Drawing(TurnId turn, boolean late, List<Object> heard) implements TurnListener {

        @Override
        public void event(TurnEvent event) {
            heard.add(event);
        }

        @Override
        public void delta(TurnDelta delta) {
            heard.add(delta);
        }
    }

    private final List<Drawing> drawings = new ArrayList<>();

    private TurnWatch watch() {
        return new TurnWatch(sessionService, turnService, CHAT, (turn, late) -> {
            Drawing drawing = new Drawing(turn, late, new ArrayList<>());
            drawings.add(drawing);
            return drawing;
        });
    }

    @Test
    void a_turn_is_drawn_by_one_drawing_from_its_first_event_through_a_wait_to_its_end() {
        watch();

        tell(text(CHAT, FIRST, "Let me run it."));
        tell(event(CHAT, FIRST, new SessionStreamEvent.Waiting()));
        tell(event(CHAT, FIRST, new SessionStreamEvent.Resumed()));
        tell(text(CHAT, FIRST, "It ran."));
        tell(event(CHAT, FIRST, done()));

        assertThat(drawings).hasSize(1);
        assertThat(drawings.getFirst().turn()).isEqualTo(FIRST);
        assertThat(drawings.getFirst().late()).as("heard from its beginning").isFalse();
        assertThat(drawings.getFirst().heard()).as("the wait is no end").hasSize(5);
    }

    @Test
    void the_next_turn_gets_a_drawing_of_its_own_once_the_first_ended() {
        watch();

        tell(text(CHAT, FIRST, "one"));
        tell(event(CHAT, FIRST, new SessionStreamEvent.Cancelled("stopped")));
        tell(text(CHAT, SECOND, "two"));

        assertThat(drawings).extracting(Drawing::turn).containsExactly(FIRST, SECOND);
        assertThat(drawings.get(1).heard()).hasSize(1);
    }

    @Test
    void a_sub_agent_is_drawn_within_the_turn_above_it_and_begins_none_itself() {
        watch();

        tell(new TurnDelta(TurnDelta.Kind.TEXT, SUB, TurnId.of("sub-turn"), Optional.of(FIRST),
                "working in the background"));
        tell(event(CHAT, FIRST, done()));
        assertThat(drawings).as("neither a sub-agent nor the end of a turn begins a drawing").isEmpty();

        tell(text(CHAT, SECOND, "asking a sub-agent"));
        tell(TurnEvent.of(SUB, Optional.of(TurnId.of("sub-turn")), Optional.of(SECOND),
                new SessionStreamEvent.Done(TurnStatus.COMPLETED, "found it", Optional.empty(), Optional.empty())));
        tell(text(CHAT, SECOND, "it found it"));

        assertThat(drawings).hasSize(1);
        assertThat(drawings.getFirst().heard()).as("the sub-agent's end is not the turn's").hasSize(3);
    }

    @Test
    void a_turn_under_way_before_the_watch_heard_the_chat_is_drawn_late_as_a_page_attaches() {
        unfinished = turn(FIRST);
        TurnWatch watch = watch();
        assertThat(drawings).as("nobody attached yet").isEmpty();

        watch.pageAttached();
        watch.pageAttached();
        tell(text(CHAT, FIRST, "the rest"));

        assertThat(drawings).hasSize(1);
        assertThat(drawings.getFirst().late()).isTrue();
        assertThat(drawings.getFirst().heard()).hasSize(1);
    }

    @Test
    void a_turn_under_way_before_the_watch_heard_the_chat_is_drawn_late_at_its_next_event_too() {
        unfinished = turn(FIRST);
        watch();

        tell(text(CHAT, FIRST, "the rest"));

        assertThat(drawings).singleElement().satisfies(drawing -> assertThat(drawing.late()).isTrue());
    }

    @Test
    void a_turn_that_begins_after_the_watch_heard_the_chat_is_not_late_even_when_a_page_attaches_first() {
        TurnWatch watch = watch();
        watch.pageAttached();
        assertThat(drawings).as("nothing runs").isEmpty();

        unfinished = turn(FIRST);
        watch.pageAttached();
        tell(text(CHAT, FIRST, "first words"));

        assertThat(drawings).singleElement().satisfies(drawing -> {
            assertThat(drawing.late()).isFalse();
            assertThat(drawing.heard()).hasSize(1);
        });
    }

    @Test
    void a_session_stream_opens_its_watch_once_and_hands_it_each_page_that_attaches() {
        SessionStreams streams = new SessionStreams();
        AtomicInteger opened = new AtomicInteger();
        unfinished = turn(FIRST);
        streams.watchWith(channelId -> {
            opened.incrementAndGet();
            return watch();
        });

        streams.bus("chat-session-chat");
        streams.bus("chat-session-chat");
        streams.pageAttached("chat-session-chat");

        assertThat(opened).hasValue(1);
        assertThat(drawings).singleElement().satisfies(drawing -> assertThat(drawing.late()).isTrue());
    }

    private void tell(TurnEvent event) {
        listeners.forEach(listener -> listener.event(event));
    }

    private void tell(TurnDelta delta) {
        listeners.forEach(listener -> listener.delta(delta));
    }

    private static SessionStreamEvent.Done done() {
        return new SessionStreamEvent.Done(TurnStatus.COMPLETED, "done", Optional.empty(), Optional.empty());
    }

    private static Turn turn(TurnId turnId) {
        return new Turn(turnId, Optional.empty(), CHAT, null, TurnStatus.RUNNING, List.of(), Optional.empty(),
                Optional.empty());
    }

    private static TurnEvent event(SessionId session, TurnId turn, StreamEvent event) {
        return TurnEvent.of(session, Optional.of(turn), Optional.empty(), event);
    }

    private static TurnDelta text(SessionId session, TurnId turn, String text) {
        return new TurnDelta(TurnDelta.Kind.TEXT, session, turn, Optional.empty(), text);
    }
}
