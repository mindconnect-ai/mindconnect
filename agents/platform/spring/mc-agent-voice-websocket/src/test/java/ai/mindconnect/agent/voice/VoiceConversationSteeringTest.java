package ai.mindconnect.agent.voice;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.port.in.AccessGuard;
import ai.mindconnect.agent.loop.domain.ContentPart;
import ai.mindconnect.agent.loop.domain.SessionDirectories;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.session.domain.SessionStatus;
import ai.mindconnect.agent.session.domain.SessionStreamEvent;
import ai.mindconnect.agent.session.domain.Steering;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnDelta;
import ai.mindconnect.agent.session.domain.TurnEvent;
import ai.mindconnect.agent.session.domain.TurnStatus;
import ai.mindconnect.agent.session.port.in.TurnListener;
import ai.mindconnect.agent.session.port.in.TurnService;
import ai.mindconnect.agent.voice.protocol.VoiceCommand;
import ai.mindconnect.agent.voice.protocol.VoiceEvent;
import ai.mindconnect.agent.api.service.auth.RequestRefusedException;
import ai.mindconnect.agent.api.rest.controller.TurnFrameStream;
import ai.mindconnect.llm.gateway.port.in.LlmTranscriptionGateway;
import ai.mindconnect.llm.management.port.out.LlmConfigRepository;
import ai.mindconnect.llm.model.domain.LlmTranscriptionResult;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * What is said while the conversation's turn runs goes into that turn, as the typed chat steers one:
 * the turn is neither cancelled nor followed by a second one. Only an explicit cancel stops it.
 */
class VoiceConversationSteeringTest {

    private static final SessionId SESSION = SessionId.of("s1");

    private final List<String> events = new CopyOnWriteArrayList<>();
    private final List<List<ContentPart>> steered = new CopyOnWriteArrayList<>();
    private final List<TurnId> cancelled = new CopyOnWriteArrayList<>();
    private final AtomicInteger submitted = new AtomicInteger();
    /** Holds each submitted turn open until the test ends it. */
    private final CountDownLatch finish = new CountDownLatch(1);
    /** What the next recording transcribes to. */
    private volatile String heard = "Mach es kürzer";
    private volatile Double confidence;
    /** Who listens to the running turn. */
    private volatile TurnListener listener;

    private final VoiceOutput output = new VoiceOutput() {
        @Override
        public void send(VoiceEvent event) {
            events.add(event instanceof VoiceEvent.Error error ? error.code().name() : event.type());
        }

        @Override
        public void sendAudio(byte[] audio) {
            events.add("audio");
        }
    };

    private final LosableAccess access = new LosableAccess();
    private final VoiceConversation conversation = conversation();

    @AfterEach
    void endTurns() {
        finish.countDown();
    }

    @Test
    void what_is_said_while_the_turn_runs_steers_it_and_cancels_nothing() throws Exception {
        conversation.start(new VoiceCommand.Start(null, SESSION.value(), null, "webm", null, "Erzähl was"));
        awaitTurnRunning();

        conversation.hush();
        say();

        await(() -> events.contains("steered"));
        assertThat(steered).singleElement().isEqualTo(List.of(new ContentPart.Text("Mach es kürzer")));
        assertThat(events).containsSubsequence("transcript", "steered");
        assertThat(submitted).as("no second turn").hasValue(1);
        assertThat(cancelled).isEmpty();
    }

    @Test
    void nothing_heard_while_the_turn_runs_changes_nothing() throws Exception {
        conversation.start(new VoiceCommand.Start(null, SESSION.value(), null, "webm", null, "Erzähl was"));
        awaitTurnRunning();
        heard = " ";

        say();

        await(() -> events.contains("NOTHING_HEARD"));
        assertThat(steered).isEmpty();
        assertThat(cancelled).isEmpty();
        assertThat(submitted).hasValue(1);
    }

    @Test
    void words_the_transcription_is_unsure_of_while_the_turn_runs_change_nothing_and_the_voice_goes_on()
            throws Exception {
        conversation.start(new VoiceCommand.Start(null, SESSION.value(), null, "webm", null, "Erzähl was"));
        awaitTurnRunning();
        heard = "Untertitel der Amara.org-Community";
        confidence = 0.05;

        conversation.hush();
        say();

        await(() -> events.contains("NOTHING_HEARD"));
        assertThat(steered).isEmpty();
        assertThat(cancelled).isEmpty();
        assertThat(submitted).hasValue(1);
    }

    @Test
    void without_a_running_turn_what_is_said_is_a_turn_of_its_own() throws Exception {
        conversation.start(new VoiceCommand.Start(null, SESSION.value(), null, "webm", null, null));

        say();

        await(() -> submitted.get() == 1);
        assertThat(steered).isEmpty();
    }

    @Test
    void an_explicit_cancel_still_cancels_the_turn() throws Exception {
        conversation.start(new VoiceCommand.Start(null, SESSION.value(), null, "webm", null, "Erzähl was"));
        awaitTurnRunning();

        conversation.cancel();

        assertThat(cancelled).containsExactly(TurnId.of("t1"));
    }

    @Test
    void who_lost_the_session_since_the_start_neither_starts_a_turn_nor_steers_one() throws Exception {
        conversation.start(new VoiceCommand.Start(null, SESSION.value(), null, "webm", null, "Erzähl was"));
        awaitTurnRunning();
        access.lost = true;

        assertThatThrownBy(this::say).isInstanceOf(RequestRefusedException.class);
        assertThatThrownBy(() -> conversation.text("Mach es kürzer")).isInstanceOf(RequestRefusedException.class);
        finish.countDown();
        await(() -> events.contains("turn_done"));
        assertThatThrownBy(() -> conversation.text("Noch eins")).isInstanceOf(RequestRefusedException.class);

        Thread.sleep(50);
        assertThat(steered).isEmpty();
        assertThat(submitted).as("no turn after the first").hasValue(1);
        assertThat(events).doesNotContain("transcript");
    }

    private void say() {
        conversation.audio(new byte[]{1, 2, 3});
        conversation.endOfUtterance();
    }

    private void awaitTurnRunning() throws InterruptedException {
        await(() -> submitted.get() == 1 && events.contains("token"));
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
        registry.provide(AccessGuard.class, () -> access);
        LlmTranscriptionGateway transcription = request -> LlmTranscriptionResult.of(heard).withConfidence(confidence);
        LlmConfigRepository configs = (LlmConfigRepository) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[]{LlmConfigRepository.class}, (proxy, method, args) -> Optional.empty());
        VoiceContext context = new VoiceContext(registry, TestSessionHandles.runtime(registry),
                new TurnFrameStream(registry), transcription, null, configs, ScopeSupplier.local(),
                new VoiceConfig("speech-to-text", "text-to-speech", "de", 1024, VoiceConfig.MIN_CONFIDENCE));
        return new VoiceConversation(context, ScopeSupplier.local().get(), UserId.of("ann"), output);
    }

    /** One turn at a time: it writes a token, then runs until the test ends; steering it is accepted. */
    private TurnService turnService() {
        TurnId id = TurnId.of("t1");
        Turn running = new Turn(id, Optional.empty(), SESSION, null, TurnStatus.RUNNING, List.of(), Optional.empty(),
                Optional.empty());
        return (TurnService) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{TurnService.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "submit" -> {
                        submitted.incrementAndGet();
                        TurnListener listener = (TurnListener) args[1];
                        this.listener = listener;
                        listener.onListening(id, () -> { });
                        Thread.ofVirtual().start(() -> {
                            listener.onDelta(new TurnDelta(TurnDelta.Kind.TEXT, SESSION, id, Optional.empty(),
                                    "Es war einmal"));
                            try {
                                finish.await(10, TimeUnit.SECONDS);
                            } catch (InterruptedException e) {
                                Thread.currentThread().interrupt();
                            }
                            listener.onEvent(TurnEvent.of(SESSION, Optional.of(id), Optional.empty(),
                                    new SessionStreamEvent.Done(TurnStatus.COMPLETED, "Es war einmal",
                                            Optional.empty(), Optional.empty())));
                            listener.onEnded(running);
                        });
                        yield id;
                    }
                    case "steer" -> {
                        @SuppressWarnings("unchecked")
                        List<ContentPart> content = (List<ContentPart>) args[1];
                        steered.add(content);
                        // Taken up before the model is asked again, as the runtime tells it.
                        listener.onEvent(TurnEvent.of(SESSION, Optional.of(id), Optional.empty(),
                                new SessionStreamEvent.Steered("m2", ((ContentPart.Text) content.getFirst()).text())));
                        yield Steering.ACCEPTED;
                    }
                    case "cancel" -> {
                        cancelled.add((TurnId) args[0]);
                        yield null;
                    }
                    case "findUnfinishedTurn" -> Optional.empty();
                    case "findTurn" -> Optional.of(running);
                    case "getOpenInterruptions" -> List.of();
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "equals" -> proxy == args[0];
                    case "toString" -> "TurnService of the test";
                    default -> throw new UnsupportedOperationException(method.getName());
                });
    }

    /** The caller talks in the session until the caller loses it. */
    private static final class LosableAccess implements AccessGuard {

        private volatile boolean lost;

        @Override
        public boolean allows(AccessAction action, AccessResource what) {
            return !lost;
        }

        @Override
        public boolean allows(UserId user, AccessAction action, AccessResource what) {
            return !lost;
        }

        @Override
        public void require(AccessAction action, AccessResource what) {
            throw new UnsupportedOperationException();
        }
    }
}
