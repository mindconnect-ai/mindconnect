package ai.mindconnect.agent.chat.service;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.StreamEvent;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnStreamEvent;
import ai.mindconnect.agent.loop.domain.TurnMessage;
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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.invocation.InvocationOnMock;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;

/**
 * A chat's watch draws every turn of the chat, whoever started it: one drawing per turn, from the
 * event the turn begins with through its waits to its end, and a turn that was under way before the
 * watch heard the chat is drawn late, from what is stored. The questions on the pages follow the
 * list of the turn service, whether a turn of the chat is under way or not: what is new there is
 * added, what is gone is taken away, what stays is not touched.
 */
class TurnWatchTest {

    private static final SessionId CHAT = SessionId.of("chat");
    private static final SessionId SUB = SessionId.of("sub");
    private static final SseEmitter PAGE = new SseEmitter();
    private static final TurnId FIRST = TurnId.of("first-turn");
    private static final TurnId SECOND = TurnId.of("second-turn");
    private static final TurnId SUB_TURN = TurnId.of("sub-turn");

    private final List<SessionListener> listeners = new CopyOnWriteArrayList<>();
    /** The chat's turn that has not ended, as the turn service tells it; null while the chat is idle. */
    private Turn unfinished;
    /** What waits in the chat's session tree, as the turn service lists it now. */
    private List<Interruption> open = List.of();
    /** What each turn has written into its session. */
    private final Map<TurnId, List<TurnMessage>> written = new java.util.HashMap<>();
    /** The turns whose end was told, as the turn service finds them afterwards. */
    private final Map<TurnId, Turn> told = new java.util.HashMap<>();

    /** Asked for anything a test does not answer, these fail. */
    private final SessionService sessionService = mock(SessionService.class, TurnWatchTest::unexpected);
    private final TurnService turnService = mock(TurnService.class, TurnWatchTest::unexpected);

    private static Object unexpected(InvocationOnMock call) {
        throw new UnsupportedOperationException(call.getMethod().getName());
    }

    @BeforeEach
    void answer_what_the_watch_asks() {
        doAnswer(call -> {
            SessionListener listener = call.getArgument(1);
            listeners.add(listener);
            return (Subscription) () -> listeners.remove(listener);
        }).when(sessionService).listen(eq(CHAT), any());
        doAnswer(call -> Optional.ofNullable(unfinished)).when(turnService).findUnfinishedTurn(CHAT);
        doAnswer(call -> open).when(turnService).getOpenInterruptions(CHAT);
        doAnswer(call -> Optional.ofNullable(told.get(call.<TurnId>getArgument(0)))).when(turnService).findTurn(any());
        doAnswer(call -> written.getOrDefault(call.<TurnId>getArgument(1), List.of()))
                .when(turnService).getMessages(any(), any());
    }

    /**
     * Each drawing the watch made: the turn, whether late, and what it heard in order — events, pieces,
     * and the turn as it stood at each wait and at its end.
     */
    private record Drawing(TurnId turn, boolean late, List<Object> heard) implements TurnListener {

        @Override
        public void event(TurnEvent event) {
            heard.add(event);
        }

        @Override
        public void delta(TurnDelta delta) {
            heard.add(delta);
        }

        @Override
        public void waiting(Turn turn) {
            heard.add(turn);
        }

        @Override
        public void ended(Turn turn) {
            heard.add(turn);
        }
    }

    private final List<Drawing> drawings = new ArrayList<>();
    /** What the watch had drawn beside the turns, in order: {@code asked c1}, {@code settled c1}, {@code attached [c1]}, {@code redraw}. */
    private final List<String> drawn = new ArrayList<>();

    private TurnWatch watch() {
        return new TurnWatch(sessionService, turnService, CHAT, new TurnWatch.Drawer() {
            @Override
            public TurnListener draw(TurnId turn, boolean late) {
                Drawing drawing = new Drawing(turn, late, new ArrayList<>());
                drawings.add(drawing);
                return drawing;
            }

            @Override
            public void asked(Interruption question) {
                drawn.add("asked " + question.id());
            }

            @Override
            public void settled(Interruption question) {
                drawn.add("settled " + question.id());
            }

            @Override
            public void attached(SseEmitter page, List<Interruption> open) {
                assertThat(page).isSameAs(PAGE);
                drawn.add("attached " + open.stream().map(Interruption::id).toList());
            }

            @Override
            public void redraw() {
                drawn.add("redraw");
            }
        });
    }

    @Test
    void a_turn_is_drawn_by_one_drawing_from_its_first_event_through_a_wait_to_its_end() {
        watch();

        tell(text(CHAT, FIRST, "Let me run it."));
        tellWaiting(turn(CHAT, FIRST, TurnStatus.INTERRUPTED, question("c1", CHAT, FIRST)));
        tell(event(CHAT, FIRST, new SessionStreamEvent.Resumed()));
        tell(text(CHAT, FIRST, "It ran."));
        tellEnded(turn(CHAT, FIRST, TurnStatus.COMPLETED));

        assertThat(drawings).hasSize(1);
        assertThat(drawings.getFirst().turn()).isEqualTo(FIRST);
        assertThat(drawings.getFirst().late()).as("heard from its beginning").isFalse();
        assertThat(drawings.getFirst().heard()).as("two pieces, the wait with its event, resumed, the end with its event")
                .hasSize(7);
        assertThat(drawings.getFirst().heard().get(2)).as("the wait is told as the turn that stands still")
                .isInstanceOfSatisfying(Turn.class, stood -> assertThat(stood.waitsForAnswer()).isTrue());
        assertThat(drawings.getFirst().heard().getLast()).as("the end is told as the turn that ended")
                .isInstanceOfSatisfying(Turn.class, ended -> assertThat(ended.status()).isEqualTo(TurnStatus.COMPLETED));
    }

    @Test
    void a_turns_wait_and_end_reach_its_drawing_when_the_questions_cannot_be_read() {
        watch();
        tell(text(CHAT, FIRST, "one"));
        Interruption question = question("c1", CHAT, FIRST);
        open = List.of(question);
        doThrow(new IllegalStateException("The store hiccups")).when(turnService).getOpenInterruptions(CHAT);

        tell(asked(question));
        tellWaiting(turn(CHAT, FIRST, TurnStatus.INTERRUPTED, question));
        tellEnded(turn(CHAT, FIRST, TurnStatus.CANCELLED));

        assertThat(drawings.getFirst().heard()).filteredOn(Turn.class::isInstance).extracting(told -> ((Turn) told).status())
                .containsExactly(TurnStatus.INTERRUPTED, TurnStatus.CANCELLED);
        assertThat(drawings.getFirst().heard()).anyMatch(told -> told instanceof TurnEvent event
                && event.event() instanceof TurnStreamEvent.MessageWritten);
        doAnswer(call -> open).when(turnService).getOpenInterruptions(CHAT);
        tell(text(CHAT, SECOND, "two"));
        tellEnded(turn(CHAT, SECOND, TurnStatus.COMPLETED));
        assertThat(drawn).as("the next look draws the card").containsExactly("asked c1");
    }

    @Test
    void the_next_turn_gets_a_drawing_of_its_own_once_the_first_ended() {
        watch();

        tell(text(CHAT, FIRST, "one"));
        tellEnded(turn(CHAT, FIRST, TurnStatus.CANCELLED));
        tell(text(CHAT, SECOND, "two"));

        assertThat(drawings).extracting(Drawing::turn).containsExactly(FIRST, SECOND);
        assertThat(drawings.get(1).heard()).hasSize(1);
    }

    @Test
    void a_sub_agent_is_drawn_within_the_turn_above_it_and_begins_none_itself() {
        watch();

        tell(new TurnDelta(TurnDelta.Kind.TEXT, SUB, SUB_TURN, Optional.of(FIRST), "working in the background"));
        tellEnded(turn(CHAT, FIRST, TurnStatus.COMPLETED));
        assertThat(drawings).as("neither a sub-agent nor the end of a turn begins a drawing").isEmpty();

        tell(text(CHAT, SECOND, "asking a sub-agent"));
        tellEnded(new Turn(SUB_TURN, Optional.of(SECOND), SUB, null, TurnStatus.COMPLETED, List.of(),
                Optional.empty(), Optional.empty()));
        tell(text(CHAT, SECOND, "it found it"));

        assertThat(drawings).hasSize(1);
        assertThat(drawings.getFirst().heard()).as("the sub-agent's end is an event of the turn, not its end")
                .hasSize(3).noneMatch(Turn.class::isInstance);
    }

    @Test
    void a_question_of_a_sub_agent_in_the_background_is_drawn_while_no_turn_of_the_chat_is_under_way() {
        watch();
        tell(text(CHAT, FIRST, "Started it in the background."));
        tellEnded(turn(CHAT, FIRST, TurnStatus.COMPLETED));

        tellAsked(question("c1", SUB, SUB_TURN));

        assertThat(drawn).containsExactly("asked c1");
        assertThat(drawings).as("it begins no drawing of a turn").hasSize(1);
    }

    @Test
    void a_question_is_drawn_when_it_is_told_before_any_turn_stands_still_with_it_and_not_again_at_each_standstill() {
        watch();
        tell(text(CHAT, FIRST, "asking a sub-agent"));
        Interruption question = question("c1", SUB, SUB_TURN);

        // The call beside the one that asks still runs: no turn stands still yet.
        tellAsked(question);
        assertThat(drawn).containsExactly("asked c1");

        // The sub-agent's turn and the chat's turn that waits for it stand still with it afterwards.
        tellWaiting(turn(SUB, SUB_TURN, TurnStatus.INTERRUPTED, question));
        tellWaiting(turn(CHAT, FIRST, TurnStatus.INTERRUPTED, question));

        assertThat(drawn).as("told three times, it is one card").containsExactly("asked c1");
        open = List.of();
        tell(answered(question, InterruptionAnswer.approve("c1")));
        assertThat(drawn).as("and the answer leaves none").containsExactly("asked c1", "settled c1");
        assertThat(drawings.getFirst().heard()).as("the chat's turn is told its own wait, not the sub-agent's")
                .filteredOn(Turn.class::isInstance).hasSize(1);
    }

    @Test
    void a_question_asked_before_anybody_heard_the_chat_is_drawn_when_a_page_attaches() {
        // Asked after the page was rendered and before its stream was there: nobody heard it told.
        unfinished = turn(CHAT, FIRST, TurnStatus.INTERRUPTED, question("c1", CHAT, FIRST));
        open = List.of(question("c1", CHAT, FIRST));
        TurnWatch watch = watch();

        watch.pageAttached(PAGE);
        assertThat(drawn).containsExactly("asked c1", "attached [c1]");

        // A second page: the first is sent nothing, so a reply typed there stays.
        watch.pageAttached(PAGE);
        assertThat(drawn).containsExactly("asked c1", "attached [c1]", "attached [c1]");
    }

    @Test
    void a_question_whose_telling_was_lost_is_drawn_when_its_turn_stands_still() {
        watch();
        tell(text(CHAT, FIRST, "Let me run it."));
        Interruption question = question("c1", CHAT, FIRST);
        open = List.of(question);

        tellWaiting(turn(CHAT, FIRST, TurnStatus.INTERRUPTED, question));

        assertThat(drawn).containsExactly("asked c1");
    }

    @Test
    void a_question_that_is_no_approval_is_drawn_as_it_is_told_and_goes_when_it_is_answered_too() {
        watch();
        Interruption asked = new Interruption(FIRST, CHAT, Interruption.USER_INPUT,
                ToolCall.of("q1", "ask_user", Map.of()), Map.of(Interruption.QUESTION, "Which stage?"), "m-q1", null);
        open = List.of(asked);

        tell(asked(asked));
        open = List.of();
        tell(answered(asked, InterruptionAnswer.text("q1", "Staging")));

        assertThat(drawn).as("drawn as it is told, and gone with its answer in words")
                .containsExactly("asked q1", "settled q1");
    }

    @Test
    void a_question_open_before_the_watch_heard_the_chat_is_drawn_when_it_is_told() {
        unfinished = turn(FIRST);
        open = List.of(question("c1", CHAT, FIRST));
        watch();

        tellAsked(question("c1", CHAT, FIRST));

        assertThat(drawn).as("no page shows it yet").containsExactly("asked c1");
    }

    @Test
    void a_question_answered_before_the_watch_heard_of_it_is_not_drawn() {
        watch();

        // Told, but answered by the time the watch hears it: the turn service lists it no more.
        tell(asked(question("c1", CHAT, FIRST)));
        tell(answered(question("c1", CHAT, FIRST), InterruptionAnswer.approve("c1")));

        assertThat(drawn).isEmpty();
    }

    @Test
    void the_second_question_of_a_call_is_a_card_of_its_own_that_the_answer_to_the_first_leaves() {
        watch();
        Interruption approval = question("c1", CHAT, FIRST);
        Interruption next = new Interruption(FIRST, CHAT, Interruption.USER_INPUT, approval.call(), Map.of(), "m-next", null);
        tellAsked(approval);

        // The call has gone on and asks again by the time the first answer is heard.
        open = List.of(next);
        tell(answered(approval, InterruptionAnswer.approve("c1")));
        tell(asked(next));

        assertThat(drawn).containsExactly("asked c1", "settled c1", "asked c1");
    }

    @Test
    void a_page_rendered_is_given_the_list_and_the_attached_pages_are_brought_to_it() {
        TurnWatch watch = watch();
        tellAsked(question("c1", CHAT, FIRST));
        open = List.of(question("c2", SUB, SUB_TURN));

        assertThat(watch.drawOpen()).isEqualTo(open);
        assertThat(drawn).containsExactly("asked c1", "settled c1", "asked c2");
    }

    @Test
    void of_two_questions_the_one_answered_goes_and_the_other_stays() {
        watch();
        tell(text(CHAT, FIRST, "asking a sub-agent"));
        Interruption first = question("c1", SUB, SUB_TURN);
        Interruption second = question("c2", SUB, SUB_TURN);

        tellAsked(first);
        open = List.of(first, second);
        tell(asked(second));
        open = List.of(second);
        tell(answered(question("c1", SUB, SUB_TURN), InterruptionAnswer.approve("c1")));
        // With the first answered the turn stands still again, with what is left: its card stands.
        tellWaiting(turn(SUB, SUB_TURN, TurnStatus.INTERRUPTED, second));

        assertThat(drawn).containsExactly("asked c1", "asked c2", "settled c1");
    }

    @Test
    void what_a_turn_asked_goes_when_the_turn_ends() {
        watch();
        tell(text(CHAT, FIRST, "Let me run it."));
        Interruption own = question("c1", CHAT, FIRST);
        Interruption subAgents = question("c2", SUB, SUB_TURN);
        tellAsked(own);
        open = List.of(own, subAgents);
        tell(asked(subAgents));
        // The turn service lists nothing of a turn that has ended.
        open = List.of(subAgents);

        tellEnded(turn(CHAT, FIRST, TurnStatus.CANCELLED));

        assertThat(drawn).as("the stopped turn's question goes, the one of a turn that still waits stays")
                .containsExactly("asked c1", "asked c2", "settled c1");
    }

    @Test
    void what_a_turn_asked_and_had_answered_is_not_taken_away_again_when_the_turn_ends() {
        watch();
        tell(text(CHAT, FIRST, "Let me run it."));
        tellAsked(question("c1", CHAT, FIRST));
        TurnMessage question = written.get(FIRST).getLast();
        written.put(FIRST, List.of(written.get(FIRST).getFirst(),
                question.withInterruptionAnswer("a1", InterruptionAnswer.approve("c1"), java.time.Instant.now(), false)));
        open = List.of();
        tell(answered(question("c1", CHAT, FIRST), InterruptionAnswer.approve("c1")));

        tellEnded(turn(CHAT, FIRST, TurnStatus.COMPLETED));

        assertThat(drawn).containsExactly("asked c1", "settled c1");
    }

    @Test
    void an_approval_nobody_answered_in_time_goes_as_one_somebody_answered() {
        watch();
        tellAsked(question("c1", SUB, SUB_TURN));
        open = List.of();

        tell(event(SUB, SUB_TURN, new TurnStreamEvent.MessageWritten(TurnMessage.interruption("c1", "deploy",
                Interruption.TOOL_APPROVAL, Map.of()).inTurn(SUB_TURN).withInterruptionAnswer("a1",
                InterruptionAnswer.reject("c1", null), java.time.Instant.now(), true))));

        assertThat(drawn).containsExactly("asked c1", "settled c1");
    }

    @Test
    void the_chat_is_redrawn_when_a_turn_beneath_it_ends_while_none_of_its_own_is_drawn() {
        watch();

        tell(text(CHAT, FIRST, "waiting for a sub-agent"));
        tellEnded(turn(SUB, SUB_TURN, TurnStatus.COMPLETED));
        tellEnded(turn(CHAT, FIRST, TurnStatus.COMPLETED));
        assertThat(drawn).as("the turn that is drawn draws what ends within it, and its own end").isEmpty();

        tellEnded(turn(SUB, TurnId.of("background-turn"), TurnStatus.COMPLETED));
        assertThat(drawn).containsExactly("redraw");
    }

    @Test
    void a_result_that_closes_a_call_of_an_ended_turn_redraws_the_chat_and_begins_no_drawing() {
        watch();
        StreamEvent closing = new ai.mindconnect.agent.loop.domain.TurnStreamEvent.MessageWritten(
                ai.mindconnect.agent.loop.domain.TurnMessage.toolResult("c1", "bash", "Cancelled", true).inTurn(FIRST));

        tell(text(CHAT, FIRST, "Let me run it."));
        tellEnded(turn(CHAT, FIRST, TurnStatus.CANCELLED));
        // Told as a call's own result is: its event, then the stored message.
        tell(event(CHAT, FIRST, new ai.mindconnect.agent.loop.domain.TurnStreamEvent.ToolCallFailed("c1", "bash", "Cancelled", Optional.empty())));
        tell(event(CHAT, FIRST, closing));

        assertThat(drawings).as("the turn that ended is not drawn anew").hasSize(1);
        assertThat(drawn).as("the stored message brings the list, once").containsExactly("redraw");
    }

    @Test
    void what_is_told_of_a_turn_after_its_end_begins_no_drawing() {
        watch();
        tell(text(CHAT, FIRST, "Let me run it."));
        tellEnded(turn(CHAT, FIRST, TurnStatus.CANCELLED));

        // A call that passed its cancel check before the stop tells what it asks, and a piece comes late.
        tell(asked(question("c1", CHAT, FIRST)));
        tell(event(CHAT, FIRST, new TurnStreamEvent.ToolCallFailed("c1", "deploy", "Cancelled", Optional.empty())));
        tell(text(CHAT, FIRST, "late"));

        assertThat(drawings).as("nobody would end it").hasSize(1);
    }

    @Test
    void a_result_that_closes_a_call_before_the_turns_end_is_heard_lands_in_the_turns_drawing() {
        watch();
        TurnEvent closing = event(CHAT, FIRST, new ai.mindconnect.agent.loop.domain.TurnStreamEvent.MessageWritten(
                ai.mindconnect.agent.loop.domain.TurnMessage.toolResult("c1", "bash", "Cancelled", true).inTurn(FIRST)));

        tell(text(CHAT, FIRST, "Let me run it."));
        told.put(FIRST, turn(CHAT, FIRST, TurnStatus.CANCELLED));
        tell(closing);
        tellEnded(turn(CHAT, FIRST, TurnStatus.CANCELLED));

        assertThat(drawings).hasSize(1);
        assertThat(drawings.getFirst().heard()).contains(closing);
        assertThat(drawn).isEmpty();
    }

    @Test
    void a_turn_under_way_before_the_watch_heard_the_chat_is_drawn_late_as_a_page_attaches() {
        unfinished = turn(FIRST);
        TurnWatch watch = watch();
        assertThat(drawings).as("nobody attached yet").isEmpty();

        watch.pageAttached(PAGE);
        watch.pageAttached(PAGE);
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
        watch.pageAttached(PAGE);
        assertThat(drawings).as("nothing runs").isEmpty();

        unfinished = turn(FIRST);
        watch.pageAttached(PAGE);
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
        streams.pageAttached("chat-session-chat", PAGE);

        assertThat(opened).hasValue(1);
        assertThat(drawings).singleElement().satisfies(drawing -> assertThat(drawing.late()).isTrue());
    }

    private void tell(TurnEvent event) {
        listeners.forEach(listener -> listener.event(event));
    }

    private void tell(TurnDelta delta) {
        listeners.forEach(listener -> listener.delta(delta));
    }

    /**
     * A question as the call that asks tells it: stored as a message of its turn and listed as open,
     * then the event that says so.
     */
    private void tellAsked(Interruption question) {
        open = List.of(question);
        tell(asked(question));
    }

    /** The question as a message of its turn, behind the call that asks it, and the event that tells that message. */
    private TurnEvent asked(Interruption question) {
        List<TurnMessage> messages = new ArrayList<>(written.getOrDefault(question.turnId(), List.of()));
        messages.add(TurnMessage.toolCalls(List.of(question.call())).inTurn(question.turnId()));
        messages.add(TurnMessage.interruption(question.id(), question.call().toolName(), question.kind(),
                question.details()).inTurn(question.turnId()).stored("m-" + question.id()));
        written.put(question.turnId(), messages);
        return event(question.sessionId(), question.turnId(), new TurnStreamEvent.MessageWritten(messages.getLast()));
    }

    /** The question told again with its answer, as whoever delivers the answer tells it. */
    private static TurnEvent answered(Interruption question, InterruptionAnswer answer) {
        return event(question.sessionId(), question.turnId(), new TurnStreamEvent.MessageWritten(
                TurnMessage.interruption(question.id(), question.call().toolName(), question.kind(), question.details())
                        .inTurn(question.turnId()).stored("m-" + question.id())
                        .withInterruptionAnswer("a1", answer, java.time.Instant.now(), false)));
    }

    /** A wait as the hub tells it: the event that says so, then the turn as it stands still. */
    private void tellWaiting(Turn turn) {
        tell(event(turn.sessionId(), turn.id(), new SessionStreamEvent.Waiting()));
        listeners.forEach(listener -> listener.waiting(turn));
    }

    /** An end as the hub tells it: the event that ends the turn, then the turn as it ended. */
    private void tellEnded(Turn turn) {
        tell(TurnEvent.of(turn.sessionId(), Optional.of(turn.id()), turn.parentId(),
                turn.status() == TurnStatus.CANCELLED ? new SessionStreamEvent.Cancelled("stopped")
                        : new SessionStreamEvent.Done(turn.status(), "done", Optional.empty(), Optional.empty())));
        told.put(turn.id(), turn);
        listeners.forEach(listener -> listener.ended(turn));
    }

    private static Turn turn(TurnId turnId) {
        return turn(CHAT, turnId, TurnStatus.RUNNING);
    }

    private static Turn turn(SessionId session, TurnId turnId, TurnStatus status, Interruption... question) {
        return new Turn(turnId, Optional.empty(), session, null, status, List.of(question), Optional.empty(),
                Optional.empty());
    }

    /** An approval the turn asks for under the call's id. */
    private static Interruption question(String callId, SessionId session, TurnId turnId) {
        return new Interruption(turnId, session, Interruption.TOOL_APPROVAL, ToolCall.of(callId, "deploy", Map.of()),
                Map.of(), "m-" + callId, null);
    }

    private static TurnEvent event(SessionId session, TurnId turn, StreamEvent event) {
        return TurnEvent.of(session, Optional.of(turn), Optional.empty(), event);
    }

    private static TurnDelta text(SessionId session, TurnId turn, String text) {
        return new TurnDelta(TurnDelta.Kind.TEXT, session, turn, Optional.empty(), text);
    }
}
