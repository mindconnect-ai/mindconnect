package ai.mindconnect.chatui.service;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.StreamEvent;
import ai.mindconnect.agent.loop.domain.TurnStreamEvent;
import ai.mindconnect.agent.session.domain.SessionEvent;
import ai.mindconnect.agent.session.domain.SessionStreamEvent;
import ai.mindconnect.agent.session.domain.TurnId;
import ai.mindconnect.agent.session.domain.TurnStatus;
import ai.mindconnect.agent.session.port.in.SessionEventListener;
import ai.mindconnect.agent.session.port.in.SessionService;
import ai.mindconnect.agent.session.port.in.Subscription;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/** A chat's watch hears the turns no request of the chat started, so an open page can draw them. */
class TurnWatchTest {

    private static final SessionId CHAT = SessionId.of("chat");
    private static final SessionId SUB = SessionId.of("sub");
    private static final TurnId REPORT = TurnId.of("report-turn");

    private SessionEventListener heard;
    private final AtomicBoolean closed = new AtomicBoolean();

    private final SessionService sessionService = (SessionService) Proxy.newProxyInstance(
            SessionService.class.getClassLoader(), new Class<?>[]{SessionService.class}, (proxy, method, args) -> {
                if (method.getName().equals("subscribeIncludingChildSessions") && args[0].equals(CHAT)) {
                    heard = (SessionEventListener) args[1];
                    return (Subscription) () -> closed.set(true);
                }
                throw new UnsupportedOperationException(method.getName());
            });

    @Test
    void a_turn_the_server_started_is_offered_and_then_followed_to_its_end() {
        List<SessionEvent> drawn = new ArrayList<>();
        List<CompletableFuture<String>> answers = new ArrayList<>();
        AtomicInteger offered = new AtomicInteger();
        new TurnWatch(sessionService, CHAT, (watch, first) -> {
            offered.incrementAndGet();
            answers.add(watch.follow(REPORT, first, drawn::add));
        }, watch -> { });

        heard.onEvent(event(CHAT, REPORT, new TurnStreamEvent.TextDelta("The researcher ")));
        heard.onEvent(event(CHAT, REPORT, new TurnStreamEvent.TextDelta("found it.")));
        heard.onEvent(event(CHAT, REPORT, new SessionStreamEvent.Done(TurnStatus.COMPLETED, "The researcher found it.",
                Optional.empty())));

        assertThat(offered).hasValue(1);
        assertThat(drawn).hasSize(3);
        assertThat(answers.getFirst()).isCompletedWithValue("The researcher found it.");
    }

    @Test
    void the_next_turn_is_offered_again_once_the_followed_one_ended() {
        AtomicInteger offered = new AtomicInteger();
        new TurnWatch(sessionService, CHAT, (watch, first) -> {
            offered.incrementAndGet();
            watch.follow(first.turnId().orElseThrow(), first, event -> { });
        }, watch -> { });

        heard.onEvent(event(CHAT, REPORT, new TurnStreamEvent.TextDelta("one")));
        heard.onEvent(event(CHAT, REPORT, new SessionStreamEvent.Cancelled("stopped")));
        heard.onEvent(event(CHAT, TurnId.of("next"), new TurnStreamEvent.TextDelta("two")));

        assertThat(offered).hasValue(2);
    }

    @Test
    void neither_a_sub_agent_nor_the_end_of_a_turn_begins_one() {
        AtomicInteger offered = new AtomicInteger();
        new TurnWatch(sessionService, CHAT, (watch, first) -> offered.incrementAndGet(), watch -> { });

        heard.onEvent(SessionEvent.of(SUB, Optional.of(TurnId.of("sub-turn")), Optional.of(REPORT),
                new TurnStreamEvent.TextDelta("working")));
        heard.onEvent(event(CHAT, REPORT, new SessionStreamEvent.Done(TurnStatus.COMPLETED, "", Optional.empty())));

        assertThat(offered).hasValue(0);
    }

    @Test
    void a_session_stream_opens_its_watch_once_and_a_request_marks_its_own_turn() {
        SessionStreams streams = new SessionStreams();
        AtomicInteger opened = new AtomicInteger();
        streams.watchWith(channelId -> {
            opened.incrementAndGet();
            return new TurnWatch(sessionService, CHAT, (watch, first) -> { }, watch -> { });
        });

        streams.bus("chat-session-chat");
        streams.bus("chat-session-chat");
        streams.ownTurn("chat-session-chat", REPORT);

        assertThat(opened).hasValue(1);
        assertThat(streams.isOwnTurn("chat-session-chat", REPORT)).isTrue();
        assertThat(streams.isOwnTurn("chat-session-chat", TurnId.of("other"))).isFalse();
    }

    @Test
    void a_page_attaching_while_a_server_turn_runs_has_it_drawn_without_waiting_for_its_next_event() {
        SessionStreams streams = new SessionStreams();
        List<SessionEvent> drawn = new ArrayList<>();
        List<CompletableFuture<String>> answers = new ArrayList<>();
        AtomicInteger offeredByEvent = new AtomicInteger();
        // The turn already runs: the watch finds it when the page attaches, not by an event.
        streams.watchWith(channelId -> new TurnWatch(sessionService, CHAT,
                (watch, first) -> offeredByEvent.incrementAndGet(),
                watch -> answers.add(watch.follow(REPORT, null, drawn::add))));

        streams.bus("chat-session-chat");
        assertThat(answers).as("nobody attached yet").isEmpty();
        streams.pageAttached("chat-session-chat");
        assertThat(answers).as("drawn as the page attaches").hasSize(1);

        streams.pageAttached("chat-session-chat");
        assertThat(answers).as("a second page while the turn is followed draws nothing more").hasSize(1);

        heard.onEvent(event(CHAT, REPORT, new TurnStreamEvent.TextDelta("the rest")));
        heard.onEvent(event(CHAT, REPORT, new SessionStreamEvent.Done(TurnStatus.COMPLETED, "all of it",
                Optional.empty())));

        assertThat(offeredByEvent).as("its events go to the drawing, not offered as a new turn").hasValue(0);
        assertThat(drawn).hasSize(2);
        assertThat(answers.getFirst()).isCompletedWithValue("all of it");
    }

    private static SessionEvent event(SessionId session, TurnId turn, StreamEvent event) {
        return SessionEvent.of(session, Optional.of(turn), Optional.empty(), event);
    }
}
