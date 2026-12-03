package ai.mindconnect.chatui.service;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.StreamEvent;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.TurnOutcome;
import ai.mindconnect.agent.loop.domain.TurnStreamEvent;
import ai.mindconnect.agent.loop.domain.Usage;
import ai.mindconnect.agent.session.domain.SessionEvent;
import ai.mindconnect.agent.session.domain.SessionStreamEvent;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnStatus;
import ai.mindconnect.agent.session.port.in.SessionEventListener;
import ai.mindconnect.agent.session.port.in.SessionService;
import ai.mindconnect.agent.session.port.in.Subscription;
import ai.mindconnect.agent.session.port.in.TurnFollow;
import ai.mindconnect.agent.session.port.in.TurnService;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * A chat's watch hears the turns no request of the chat started, so an open page can draw them, and
 * follows such a turn to its first standstill, from its first event on.
 */
class TurnWatchTest {

    private static final SessionId CHAT = SessionId.of("chat");
    private static final SessionId SUB = SessionId.of("sub");
    private static final TurnId REPORT = TurnId.of("report-turn");

    /** The watch's own subscription first, then the follows'. */
    private final List<Subscriber> listeners = new CopyOnWriteArrayList<>();

    /**
     * One subscription as a session's stream keeps it: it hears what was told after it subscribed, in
     * order, one event at a time — what is told while it still handles an event waits for it.
     */
    private static final class Subscriber {
        private final SessionEventListener listener;
        private final java.util.ArrayDeque<SessionEvent> waiting = new java.util.ArrayDeque<>();
        private boolean handling;

        Subscriber(SessionEventListener listener) {
            this.listener = listener;
        }

        void tell(SessionEvent event) {
            synchronized (this) {
                waiting.add(event);
                if (handling) return;
                handling = true;
            }
            while (true) {
                SessionEvent next;
                synchronized (this) {
                    next = waiting.poll();
                    if (next == null) {
                        handling = false;
                        return;
                    }
                }
                listener.onEvent(next);
            }
        }
    }
    private final Map<TurnId, Turn> turns = new ConcurrentHashMap<>();

    private final SessionService sessionService = (SessionService) Proxy.newProxyInstance(
            SessionService.class.getClassLoader(), new Class<?>[]{SessionService.class}, (proxy, method, args) -> {
                if (method.getName().equals("subscribeIncludingChildSessions") && args[0].equals(CHAT)) {
                    Subscriber subscriber = new Subscriber((SessionEventListener) args[1]);
                    listeners.add(subscriber);
                    return (Subscription) () -> listeners.remove(subscriber);
                }
                throw new UnsupportedOperationException(method.getName());
            });

    /** Everything told so far, which a follow hears again from its turn's first event on. */
    private final List<SessionEvent> told = new CopyOnWriteArrayList<>();

    private final TurnService turnService = (TurnService) Proxy.newProxyInstance(
            TurnService.class.getClassLoader(), new Class<?>[]{TurnService.class}, (proxy, method, args) -> switch (method.getName()) {
                case "follow" -> follow((TurnId) args[0], (SessionEventListener) args[1]);
                default -> throw new UnsupportedOperationException(method.getName());
            });

    /** As the turn service follows: from the turn's first event on, to its standstill told by a stop. */
    private TurnFollow follow(TurnId turnId, SessionEventListener live) {
        CompletableFuture<Turn> standstill = new CompletableFuture<>();
        Subscriber[] subscribed = new Subscriber[1];
        subscribed[0] = new Subscriber(event -> {
            if (standstill.isDone()) return;
            live.onEvent(event);
            event.stopOf(turnId).filter(Turn::standsStill).ifPresent(standstill::complete);
        });
        told.stream().dropWhile(event -> event.turnId().filter(turnId::equals).isEmpty()).forEach(subscribed[0]::tell);
        listeners.add(subscribed[0]);
        return new TurnFollow() {
            @Override
            public Turn turn() {
                return turns.get(turnId);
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
                listeners.remove(subscribed[0]);
            }
        };
    }

    private TurnWatch watch(java.util.function.BiConsumer<TurnWatch, SessionEvent> onTurn,
                            java.util.function.Consumer<TurnWatch> onAttach) {
        return new TurnWatch(sessionService, turnService, CHAT, onTurn, onAttach);
    }

    @Test
    void a_turn_the_server_started_is_offered_and_then_followed_to_its_end() {
        List<SessionEvent> drawn = new ArrayList<>();
        List<CompletableFuture<String>> answers = new ArrayList<>();
        AtomicInteger offered = new AtomicInteger();
        turnStands(REPORT, TurnStatus.RUNNING, null);
        watch((watch, first) -> {
            offered.incrementAndGet();
            answers.add(watch.follow(REPORT, drawn::add));
        }, watch -> { });

        tell(event(CHAT, REPORT, new TurnStreamEvent.TextDelta("The researcher ")));
        tell(event(CHAT, REPORT, new TurnStreamEvent.TextDelta("found it.")));
        turnStands(REPORT, TurnStatus.COMPLETED, "The researcher found it.");
        tell(event(CHAT, REPORT, new SessionStreamEvent.Done(TurnStatus.COMPLETED, "The researcher found it.",
                Optional.empty(), Optional.empty())));

        assertThat(offered).hasValue(1);
        assertThat(drawn).hasSize(3);
        assertThat(answers.getFirst()).isCompletedWithValue("The researcher found it.");
    }

    @Test
    void a_followed_turn_that_waits_for_an_answer_is_let_go_there() {
        List<CompletableFuture<String>> answers = new ArrayList<>();
        turnStands(REPORT, TurnStatus.RUNNING, null);
        watch((watch, first) -> answers.add(watch.follow(REPORT, event -> { })), watch -> { });

        tell(event(CHAT, REPORT, new TurnStreamEvent.TextDelta("one")));
        turnStands(REPORT, TurnStatus.INTERRUPTED, null);
        tell(event(CHAT, REPORT, new SessionStreamEvent.Waiting()));

        assertThat(answers.getFirst()).isCompletedWithValue("");
        assertThat(listeners).as("only the watch's own subscription is left").hasSize(1);
    }

    @Test
    void the_next_turn_is_offered_again_once_the_followed_one_ended() {
        AtomicInteger offered = new AtomicInteger();
        turnStands(REPORT, TurnStatus.RUNNING, null);
        watch((watch, first) -> {
            offered.incrementAndGet();
            watch.follow(first.turnId().orElseThrow(), event -> { });
        }, watch -> { });

        tell(event(CHAT, REPORT, new TurnStreamEvent.TextDelta("one")));
        turnStands(REPORT, TurnStatus.CANCELLED, null);
        tell(event(CHAT, REPORT, new SessionStreamEvent.Cancelled("stopped")));
        turnStands(TurnId.of("next"), TurnStatus.RUNNING, null);
        tell(event(CHAT, TurnId.of("next"), new TurnStreamEvent.TextDelta("two")));

        assertThat(offered).hasValue(2);
    }

    @Test
    void neither_a_sub_agent_nor_the_end_of_a_turn_begins_one() {
        AtomicInteger offered = new AtomicInteger();
        watch((watch, first) -> offered.incrementAndGet(), watch -> { });

        tell(SessionEvent.of(SUB, Optional.of(TurnId.of("sub-turn")), Optional.of(REPORT),
                new TurnStreamEvent.TextDelta("working")));
        tell(event(CHAT, REPORT, new SessionStreamEvent.Done(TurnStatus.COMPLETED, "", Optional.empty(), Optional.empty())));

        assertThat(offered).hasValue(0);
    }

    @Test
    void a_session_stream_opens_its_watch_once_and_a_request_marks_its_own_turn() {
        SessionStreams streams = new SessionStreams();
        AtomicInteger opened = new AtomicInteger();
        streams.watchWith(channelId -> {
            opened.incrementAndGet();
            return watch((watch, first) -> { }, watch -> { });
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
        turnStands(REPORT, TurnStatus.RUNNING, null);
        // The turn already runs: the watch finds it when the page attaches, not by an event.
        streams.watchWith(channelId -> watch(
                (watch, first) -> offeredByEvent.incrementAndGet(),
                watch -> answers.add(watch.follow(REPORT, drawn::add))));

        streams.bus("chat-session-chat");
        assertThat(answers).as("nobody attached yet").isEmpty();
        streams.pageAttached("chat-session-chat");
        assertThat(answers).as("drawn as the page attaches").hasSize(1);

        streams.pageAttached("chat-session-chat");
        assertThat(answers).as("a second page while the turn is followed draws nothing more").hasSize(1);

        tell(event(CHAT, REPORT, new TurnStreamEvent.TextDelta("the rest")));
        turnStands(REPORT, TurnStatus.COMPLETED, "all of it");
        tell(event(CHAT, REPORT, new SessionStreamEvent.Done(TurnStatus.COMPLETED, "all of it",
                Optional.empty(), Optional.empty())));

        assertThat(offeredByEvent).as("its events go to the drawing, not offered as a new turn").hasValue(0);
        assertThat(drawn).hasSize(2);
        assertThat(answers.getFirst()).isCompletedWithValue("all of it");
    }

    @Test
    void the_chat_reads_a_waiting_turn_as_no_answer_yet_and_a_cancelled_or_failed_one_as_a_failure() {
        assertThat(TurnWatch.answerOf(turn(REPORT, TurnStatus.INTERRUPTED, null))).isEmpty();
        assertThat(TurnWatch.answerOf(turn(REPORT, TurnStatus.COMPLETED, "done"))).isEqualTo("done");
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> TurnWatch.answerOf(turn(REPORT, TurnStatus.CANCELLED, null)))
                .isInstanceOf(java.util.concurrent.CancellationException.class);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> TurnWatch.answerOf(turn(REPORT, TurnStatus.FAILED, null)))
                .isInstanceOf(IllegalStateException.class);
    }

    /** As a session's stream tells it: every subscription hears it, the watch's first. */
    private void tell(SessionEvent event) {
        told.add(event);
        List.copyOf(listeners).forEach(subscriber -> subscriber.tell(event));
    }

    private void turnStands(TurnId turnId, TurnStatus status, String answer) {
        turns.put(turnId, turn(turnId, status, answer));
    }

    private static Turn turn(TurnId turnId, TurnStatus status, String answer) {
        return new Turn(turnId, Optional.empty(), CHAT, null, status, List.of(),
                answer == null ? Optional.empty()
                        : Optional.of(TurnOutcome.completed(Usage.ZERO, 1, TurnMessage.assistant(answer))),
                Optional.empty());
    }

    /** A stop carries the turn as it stands then, as the runtime's stops do. */
    private SessionEvent event(SessionId session, TurnId turn, StreamEvent event) {
        SessionEvent told = SessionEvent.of(session, Optional.of(turn), Optional.empty(), event);
        return event instanceof SessionStreamEvent && turns.containsKey(turn)
                ? told.withStoppedTurns(List.of(turns.get(turn))) : told;
    }
}
