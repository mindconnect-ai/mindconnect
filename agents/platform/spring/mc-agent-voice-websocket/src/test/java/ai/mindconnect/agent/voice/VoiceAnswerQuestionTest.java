package ai.mindconnect.agent.voice;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.SessionDirectories;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.domain.SessionAgent;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.session.domain.AnswerDelivery;
import ai.mindconnect.agent.session.domain.SessionStatus;
import ai.mindconnect.agent.session.domain.SessionStreamEvent;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnDelta;
import ai.mindconnect.agent.session.domain.TurnEvent;
import ai.mindconnect.agent.session.domain.TurnStatus;
import ai.mindconnect.agent.session.port.in.Subscription;
import ai.mindconnect.agent.session.port.in.TurnListener;
import ai.mindconnect.agent.session.port.in.TurnService;
import ai.mindconnect.agent.voice.protocol.VoiceCommand;
import ai.mindconnect.agent.voice.protocol.VoiceEvent;
import ai.mindconnect.agent.api.service.auth.RequestRefusedException;
import ai.mindconnect.agent.api.service.auth.SessionAccess;
import ai.mindconnect.agent.api.service.SessionTurnService;
import ai.mindconnect.agent.api.rest.service.TurnFrameStream;
import ai.mindconnect.llm.gateway.port.in.LlmSpeechGateway;
import ai.mindconnect.llm.gateway.port.in.LlmTranscriptionGateway;
import ai.mindconnect.llm.management.port.out.LlmConfigRepository;
import ai.mindconnect.llm.model.domain.LlmSpeechResult;
import ai.mindconnect.llm.model.domain.LlmTranscriptionResult;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * A turn that waits for a tool approval or a question to the user is asked aloud, when the agent's
 * {@code voice.answerQuestionByVoice} says so, and the next utterance answers it: the turn goes on and
 * what it says then is spoken. Off, the conversation behaves as before: the next utterance is a new turn.
 */
class VoiceAnswerQuestionTest {

    private static final SessionId SESSION = SessionId.of("s1");
    private static final TurnId TURN = TurnId.of("t1");
    private static final Interruption APPROVAL = new Interruption(TURN, SESSION, Interruption.TOOL_APPROVAL,
            ToolCall.of("c1", "delete_file", Map.of()), Map.of(), null, null);
    private static final Interruption SECOND_APPROVAL = new Interruption(TURN, SESSION, Interruption.TOOL_APPROVAL,
            ToolCall.of("c2", "send_mail", Map.of()), Map.of(), null, null);
    private static final Interruption QUESTION = new Interruption(TURN, SESSION, Interruption.USER_INPUT,
            ToolCall.of("c3", "ask_user", Map.of()), Map.of(Interruption.QUESTION, "Welche Datei?"), null, null);
    private static final String ASKED = "speech: Darf ich delete file ausführen? Ja oder nein?";

    private final List<String> events = new CopyOnWriteArrayList<>();
    private final List<InterruptionAnswer> answers = new CopyOnWriteArrayList<>();
    private final List<TurnId> cancelled = new CopyOnWriteArrayList<>();
    private final AtomicInteger submitted = new AtomicInteger();
    /** What waits for an answer: what the first turn asks, until it is answered. */
    private final List<Interruption> open = new CopyOnWriteArrayList<>();
    private volatile List<Interruption> asks = List.of(APPROVAL);
    private volatile TurnListener following;
    private volatile Turn current;
    /** Whether the question was answered in the chat before the voice answer arrives. */
    private volatile boolean answeredElsewhere;
    private volatile Map<String, Object> setting = Map.of("enabled", true);
    /** What the next recording transcribes to. */
    private volatile String heard = "Ja";
    private volatile Double confidence;

    private final OwnSessionAccess access = new OwnSessionAccess();

    private final VoiceOutput output = new VoiceOutput() {
        @Override
        public void send(VoiceEvent event) {
            events.add(switch (event) {
                case VoiceEvent.Speech speech -> "speech: " + speech.text();
                case VoiceEvent.Incomplete incomplete -> "incomplete: " + incomplete.answerByVoice();
                case VoiceEvent.Error error -> error.code().name();
                default -> event.type();
            });
        }

        @Override
        public void sendAudio(byte[] audio) {
        }
    };

    @Test
    void an_approval_is_asked_aloud_and_a_yes_approves_it_and_what_follows_is_spoken() throws Exception {
        VoiceConversation conversation = waitingConversation();

        say(conversation, "Ja, mach das.");

        await(() -> events.contains("done"));
        assertThat(answers).containsExactly(InterruptionAnswer.approve("c1"));
        assertThat(events).containsSubsequence("incomplete: true", ASKED, "turn_done", "transcript", "answered",
                "speech: Erledigt, die Datei ist weg.", "done", "turn_done");
        assertThat(submitted).as("the answer starts no turn").hasValue(1);
        assertThat(cancelled).isEmpty();
    }

    @Test
    void who_lost_the_session_since_the_start_does_not_answer_and_the_question_stays_open() throws Exception {
        VoiceConversation conversation = waitingConversation();
        access.lost = true;

        assertThatThrownBy(() -> say(conversation, "Ja, mach das.")).isInstanceOf(RequestRefusedException.class);

        Thread.sleep(50);
        assertThat(answers).isEmpty();
        assertThat(open).containsExactly(APPROVAL);
        assertThat(submitted).hasValue(1);
        assertThat(events).doesNotContain("transcript", "answered");
    }

    @Test
    void a_no_rejects_it_with_what_was_said_as_note() throws Exception {
        VoiceConversation conversation = waitingConversation();

        say(conversation, "Nein, lass das.");

        await(() -> events.contains("done"));
        assertThat(answers).containsExactly(InterruptionAnswer.reject("c1", "Nein, lass das."));
    }

    @Test
    void an_answer_that_is_neither_yes_nor_no_is_not_understood_and_the_question_stays_open() throws Exception {
        VoiceConversation conversation = waitingConversation();

        say(conversation, "Untertitel der Amara.org-Community");

        await(() -> events.contains("speech: Das habe ich nicht verstanden. Ja oder nein?"));
        assertThat(answers).isEmpty();
        say(conversation, "Okay");
        await(() -> events.contains("done"));
        assertThat(answers).containsExactly(InterruptionAnswer.approve("c1"));
        assertThat(submitted).hasValue(1);
        assertThat(cancelled).isEmpty();
    }

    @Test
    void nothing_heard_changes_nothing_and_the_question_stays_open() throws Exception {
        VoiceConversation conversation = waitingConversation();

        say(conversation, " ");

        await(() -> events.contains("NOTHING_HEARD"));
        say(conversation, "ja");
        await(() -> events.contains("done"));
        assertThat(answers).containsExactly(InterruptionAnswer.approve("c1"));
        assertThat(cancelled).isEmpty();
    }

    @Test
    void a_yes_the_transcription_is_unsure_of_is_nothing_heard_and_the_question_stays_open() throws Exception {
        VoiceConversation conversation = waitingConversation();
        confidence = 0.1;

        say(conversation, "Ja");

        await(() -> events.contains("NOTHING_HEARD"));
        assertThat(answers).isEmpty();
        confidence = 0.9;
        say(conversation, "Ja");
        await(() -> events.contains("done"));
        assertThat(answers).containsExactly(InterruptionAnswer.approve("c1"));
    }

    @Test
    void a_question_to_the_user_is_asked_as_it_is_and_what_is_said_is_the_answer() throws Exception {
        asks = List.of(QUESTION);
        VoiceConversation conversation = waitingConversation("speech: Welche Datei?");

        say(conversation, "Die alte vom Montag");

        await(() -> events.contains("done"));
        assertThat(answers).containsExactly(InterruptionAnswer.text("c3", "Die alte vom Montag"));
    }

    @Test
    void several_questions_are_asked_one_after_another() throws Exception {
        asks = List.of(APPROVAL, SECOND_APPROVAL);
        VoiceConversation conversation = waitingConversation();

        say(conversation, "ja");
        await(() -> events.contains("speech: Darf ich send mail ausführen? Ja oder nein?"));
        say(conversation, "nein");

        await(() -> events.contains("done"));
        assertThat(answers).containsExactly(InterruptionAnswer.approve("c1"), InterruptionAnswer.reject("c2", "nein"));
        assertThat(submitted).hasValue(1);
    }

    @Test
    void an_answer_after_the_question_was_answered_elsewhere_is_a_turn_of_its_own() throws Exception {
        VoiceConversation conversation = waitingConversation();
        answeredElsewhere = true;

        say(conversation, "Ja");

        await(() -> submitted.get() == 2 && events.contains("done"));
        assertThat(events).doesNotContain("answered");
        assertThat(cancelled).isEmpty();
    }

    @Test
    void off_the_question_is_not_asked_and_the_next_utterance_is_a_new_turn_as_before() throws Exception {
        setting = Map.of();
        VoiceConversation conversation = conversation();
        conversation.start(new VoiceCommand.Start(null, SESSION.value(), null, "webm", null, "Lösch die Datei"));
        await(() -> events.contains("turn_done"));
        assertThat(events).contains("incomplete: false").noneMatch(event -> event.startsWith("speech: Darf"));

        say(conversation, "Ja");

        await(() -> submitted.get() == 2);
        assertThat(answers).isEmpty();
        assertThat(cancelled).as("the waiting turn is cancelled, as today").containsExactly(TURN);
    }

    @Test
    void cancel_still_cancels_the_waiting_turn() throws Exception {
        VoiceConversation conversation = waitingConversation();

        conversation.cancel();

        assertThat(cancelled).containsExactly(TURN);
        assertThat(answers).isEmpty();
    }

    private VoiceConversation waitingConversation() throws InterruptedException {
        return waitingConversation(ASKED);
    }

    /** A conversation whose first turn waits, and asked {@code asked} aloud. */
    private VoiceConversation waitingConversation(String asked) throws InterruptedException {
        VoiceConversation conversation = conversation();
        conversation.start(new VoiceCommand.Start(null, SESSION.value(), null, "webm", null, "Lösch die Datei"));
        await(() -> events.contains(asked) && events.contains("turn_done"));
        return conversation;
    }

    private void say(VoiceConversation conversation, String said) {
        heard = said;
        conversation.audio(new byte[]{1, 2, 3});
        conversation.endOfUtterance();
    }

    private static void await(BooleanSupplier condition) throws InterruptedException {
        for (int i = 0; i < 300 && !condition.getAsBoolean(); i++) {
            Thread.sleep(10);
        }
        assertThat(condition.getAsBoolean()).as("in time").isTrue();
    }

    private VoiceConversation conversation() {
        DefaultPluginRegistry registry = new DefaultPluginRegistry();
        TurnService turns = turnService();
        registry.provide(TurnService.class, () -> turns);
        SessionManagement sessions = sessionManagement();
        registry.provide(SessionManagement.class, () -> sessions);
        LlmTranscriptionGateway transcription = request -> LlmTranscriptionResult.of(heard).withConfidence(confidence);
        LlmSpeechGateway speech = request ->
                new LlmSpeechResult(request.text().getBytes(StandardCharsets.UTF_8), "audio/mpeg");
        LlmConfigRepository configs = (LlmConfigRepository) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[]{LlmConfigRepository.class}, (proxy, method, args) ->
                        method.getName().equals("findResolvedByName") ? Optional.of("text-to-speech") : Optional.empty());
        VoiceContext context = new VoiceContext(registry, null, access, new SessionTurnService(registry),
                new TurnFrameStream(registry), transcription, speech, configs, ScopeSupplier.local(),
                new VoiceConfig("speech-to-text", "text-to-speech", "de", 1024, VoiceConfig.MIN_CONFIDENCE));
        return new VoiceConversation(context, ScopeSupplier.local().get(), UserId.of("ann"), output);
    }

    /** The session runs on an agent whose voice setting is {@link #setting}. */
    private SessionManagement sessionManagement() {
        return (SessionManagement) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[]{SessionManagement.class}, (proxy, method, args) -> {
                    if (!method.getName().equals("findSession")) throw new UnsupportedOperationException(method.getName());
                    AgentDefinition agent = AgentDefinition.of("assistant", "model")
                            .withMetadata("voice", Map.of(AnswerQuestionByVoice.KEY, setting));
                    return Optional.of(new ManagedSession(SESSION, UserId.of("ann"), Optional.empty(),
                            Optional.of(new SessionAgent(agent, false, Optional.empty())), Optional.empty(),
                            ManagedSession.CHAT, SessionStatus.IDLE, SessionDirectories.NONE, Instant.EPOCH, Map.of()));
                });
    }

    /**
     * The first turn asks {@link #asks} and waits; every answer is delivered unless it was
     * {@link #answeredElsewhere}, and the turn then asks what is still open or comes to its end. A later
     * turn ends at once.
     */
    private TurnService turnService() {
        return (TurnService) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{TurnService.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "submit" -> {
                        TurnId id = submitted.incrementAndGet() == 1 ? TURN : TurnId.of("t" + submitted.get());
                        TurnListener listener = (TurnListener) args[1];
                        listener.listening(id, () -> { });
                        following = listener;
                        if (id.equals(TURN)) {
                            open.addAll(asks);
                            Thread.ofVirtual().start(() -> standStill(listener));
                        } else {
                            Thread.ofVirtual().start(() -> end(listener, id, "Wie bitte?"));
                        }
                        yield id;
                    }
                    case "listen" -> {
                        following = (TurnListener) args[1];
                        following.listening((TurnId) args[0], () -> { });
                        yield (Subscription) () -> { };
                    }
                    case "submitResume" -> {
                        @SuppressWarnings("unchecked")
                        InterruptionAnswer answer = ((List<InterruptionAnswer>) args[1]).getFirst();
                        if (answeredElsewhere || open.isEmpty()) {
                            yield new AnswerDelivery(List.of(), List.of(new AnswerDelivery.NotDelivered(answer,
                                    AnswerDelivery.NotDelivered.Reason.NOT_WAITING)));
                        }
                        answers.add(answer);
                        open.removeFirst();
                        TurnListener listener = following;
                        Thread.ofVirtual().start(() -> {
                            if (open.isEmpty()) end(listener, TURN, "Erledigt, die Datei ist weg.");
                            else standStill(listener);
                        });
                        yield new AnswerDelivery(List.of(TURN), List.of());
                    }
                    case "cancel" -> {
                        cancelled.add((TurnId) args[0]);
                        yield null;
                    }
                    case "getOpenInterruptions" -> answeredElsewhere ? List.of() : List.copyOf(open);
                    case "findUnfinishedTurn" -> Optional.empty();
                    case "findTurn" -> Optional.ofNullable(answeredElsewhere ? null : current);
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "equals" -> proxy == args[0];
                    case "toString" -> "TurnService of the test";
                    default -> throw new UnsupportedOperationException(method.getName());
                });
    }

    private void standStill(TurnListener listener) {
        current = stood(TURN, TurnStatus.INTERRUPTED);
        listener.waiting(current);
    }

    private void end(TurnListener listener, TurnId id, String text) {
        listener.delta(new TurnDelta(TurnDelta.Kind.TEXT, SESSION, id, Optional.empty(), text));
        listener.event(TurnEvent.of(SESSION, Optional.of(id), Optional.empty(),
                new SessionStreamEvent.Done(TurnStatus.COMPLETED, text, Optional.empty(), Optional.empty())));
        current = stood(id, TurnStatus.COMPLETED);
        listener.ended(current);
    }

    private static Turn stood(TurnId id, TurnStatus status) {
        return new Turn(id, Optional.empty(), SESSION, null, status, List.of(), Optional.empty(), Optional.empty());
    }

    /** The caller's own session, until the caller loses it. */
    private static final class OwnSessionAccess extends SessionAccess {

        private volatile boolean lost;

        OwnSessionAccess() {
            super(null, null);
        }

        @Override
        public ManagedSession require(SessionId sessionId, UserId caller, AccessAction action) {
            if (lost) {
                throw new RequestRefusedException(RequestRefusedException.Reason.NOT_FOUND, "No such session");
            }
            return new ManagedSession(sessionId, caller, Optional.empty(), Optional.empty(), Optional.empty(),
                    ManagedSession.CHAT, SessionStatus.IDLE, SessionDirectories.NONE, Instant.EPOCH, Map.of());
        }
    }
}
