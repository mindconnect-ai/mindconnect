package ai.mindconnect.chatui.service;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.StreamEvent;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnStreamEvent;
import ai.mindconnect.agent.session.domain.SessionEvent;
import ai.mindconnect.agent.session.domain.SessionStreamEvent;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnStatus;
import ai.mindconnect.agent.session.port.in.SessionEventListener;
import ai.mindconnect.agent.session.port.in.SessionService;
import ai.mindconnect.agent.session.port.in.Subscription;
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

    private final List<SessionEventListener> listeners = new CopyOnWriteArrayList<>();
    /** The chat's turn that has not ended, as the turn service tells it; null while the chat is idle. */
    private Turn unfinished;

    private final SessionService sessionService = (SessionService) Proxy.newProxyInstance(
            SessionService.class.getClassLoader(), new Class<?>[]{SessionService.class}, (proxy, method, args) -> {
                if (method.getName().equals("subscribeIncludingChildSessions") && args[0].equals(CHAT)) {
                    SessionEventListener listener = (SessionEventListener) args[1];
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

    /** Each drawing the watch made: the turn, whether late, and what it heard. */
    private record Drawing(TurnId turn, boolean late, List<SessionEvent> heard) { }

    private final List<Drawing> drawings = new ArrayList<>();

    private TurnWatch watch() {
        return new TurnWatch(sessionService, turnService, CHAT, (turn, late) -> {
            Drawing drawing = new Drawing(turn, late, new ArrayList<>());
            drawings.add(drawing);
            return drawing.heard()::add;
        });
    }

    @Test
    void a_turn_is_drawn_by_one_drawing_from_its_first_event_through_a_wait_to_its_end() {
        watch();

        tell(event(CHAT, FIRST, new TurnStreamEvent.TextDelta("Let me run it.")));
        tell(event(CHAT, FIRST, new SessionStreamEvent.Waiting()));
        tell(event(CHAT, FIRST, new SessionStreamEvent.Resumed()));
        tell(event(CHAT, FIRST, new TurnStreamEvent.TextDelta("It ran.")));
        tell(event(CHAT, FIRST, done()));

        assertThat(drawings).hasSize(1);
        assertThat(drawings.getFirst().turn()).isEqualTo(FIRST);
        assertThat(drawings.getFirst().late()).as("heard from its beginning").isFalse();
        assertThat(drawings.getFirst().heard()).as("the wait is no end").hasSize(5);
    }

    @Test
    void the_next_turn_gets_a_drawing_of_its_own_once_the_first_ended() {
        watch();

        tell(event(CHAT, FIRST, new TurnStreamEvent.TextDelta("one")));
        tell(event(CHAT, FIRST, new SessionStreamEvent.Cancelled("stopped")));
        tell(event(CHAT, SECOND, new TurnStreamEvent.TextDelta("two")));

        assertThat(drawings).extracting(Drawing::turn).containsExactly(FIRST, SECOND);
        assertThat(drawings.get(1).heard()).hasSize(1);
    }

    @Test
    void a_sub_agent_is_drawn_within_the_turn_above_it_and_begins_none_itself() {
        watch();

        tell(SessionEvent.of(SUB, Optional.of(TurnId.of("sub-turn")), Optional.of(FIRST),
                new TurnStreamEvent.TextDelta("working in the background")));
        tell(event(CHAT, FIRST, done()));
        assertThat(drawings).as("neither a sub-agent nor the end of a turn begins a drawing").isEmpty();

        tell(event(CHAT, SECOND, new TurnStreamEvent.TextDelta("asking a sub-agent")));
        tell(SessionEvent.of(SUB, Optional.of(TurnId.of("sub-turn")), Optional.of(SECOND),
                new SessionStreamEvent.Done(TurnStatus.COMPLETED, "found it", Optional.empty(), Optional.empty())));
        tell(event(CHAT, SECOND, new TurnStreamEvent.TextDelta("it found it")));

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
        tell(event(CHAT, FIRST, new TurnStreamEvent.TextDelta("the rest")));

        assertThat(drawings).hasSize(1);
        assertThat(drawings.getFirst().late()).isTrue();
        assertThat(drawings.getFirst().heard()).hasSize(1);
    }

    @Test
    void a_turn_under_way_before_the_watch_heard_the_chat_is_drawn_late_at_its_next_event_too() {
        unfinished = turn(FIRST);
        watch();

        tell(event(CHAT, FIRST, new TurnStreamEvent.TextDelta("the rest")));

        assertThat(drawings).singleElement().satisfies(drawing -> assertThat(drawing.late()).isTrue());
    }

    @Test
    void a_turn_that_begins_after_the_watch_heard_the_chat_is_not_late_even_when_a_page_attaches_first() {
        TurnWatch watch = watch();
        watch.pageAttached();
        assertThat(drawings).as("nothing runs").isEmpty();

        unfinished = turn(FIRST);
        watch.pageAttached();
        tell(event(CHAT, FIRST, new TurnStreamEvent.TextDelta("first words")));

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

    private void tell(SessionEvent event) {
        listeners.forEach(listener -> listener.onEvent(event));
    }

    private static SessionStreamEvent.Done done() {
        return new SessionStreamEvent.Done(TurnStatus.COMPLETED, "done", Optional.empty(), Optional.empty());
    }

    private static Turn turn(TurnId turnId) {
        return new Turn(turnId, Optional.empty(), CHAT, null, TurnStatus.RUNNING, List.of(), Optional.empty(),
                Optional.empty());
    }

    private static SessionEvent event(SessionId session, TurnId turn, StreamEvent event) {
        return SessionEvent.of(session, Optional.of(turn), Optional.empty(), event);
    }
}
