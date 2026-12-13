package ai.mindconnect.agent.voice;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.api.rest.service.TurnFrameStream;
import ai.mindconnect.agent.api.service.AgentVoiceSetting;
import ai.mindconnect.agent.api.service.SessionTurnService;
import ai.mindconnect.agent.api.service.auth.SessionAccess;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.SessionDirectories;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.domain.SessionAgent;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.session.domain.SessionStatus;
import ai.mindconnect.agent.session.domain.SessionStreamEvent;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnDelta;
import ai.mindconnect.agent.session.domain.TurnEvent;
import ai.mindconnect.agent.session.domain.TurnStatus;
import ai.mindconnect.agent.session.port.in.TurnListener;
import ai.mindconnect.agent.session.port.in.TurnService;
import ai.mindconnect.agent.voice.protocol.VoiceCommand;
import ai.mindconnect.agent.voice.protocol.VoiceEvent;
import ai.mindconnect.llm.gateway.port.in.LlmSpeechGateway;
import ai.mindconnect.llm.gateway.port.in.LlmTranscriptionGateway;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.port.out.LlmConfigRepository;
import ai.mindconnect.llm.model.domain.LlmSpeechResult;
import ai.mindconnect.llm.model.domain.LlmTranscriptionResult;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * An agent's greeting ({@code voice.greeting}) is spoken when a voice conversation opens, right after
 * {@code ready}, with the agent's text-to-speech config and no turn; not when it is blank, when speech is
 * off, or when the start carries a message. Talking over it, saying something, or closing stops it.
 */
class VoiceGreetingTest {

    private static final SessionId SESSION = SessionId.of("s1");
    private static final String GREETING = "Hallo, hier ist Ida.";
    private static final String ANSWER = "Morgen scheint die Sonne.";

    private final List<String> events = new CopyOnWriteArrayList<>();
    private final List<String> spokenWith = new CopyOnWriteArrayList<>();
    private final List<String> interrupted = new CopyOnWriteArrayList<>();
    private final AtomicInteger submitted = new AtomicInteger();
    private final CountDownLatch greetingAsked = new CountDownLatch(1);
    private volatile CountDownLatch holdGreeting = new CountDownLatch(0);
    private volatile boolean greetingFails;
    private volatile Set<String> existing = Set.of("speech-to-text", "text-to-speech", "agent-tts");
    private volatile Map<String, Object> voiceSetting = Map.of(
            AgentVoiceSetting.TEXT_TO_SPEECH, "agent-tts", AgentVoiceSetting.GREETING, GREETING);

    private final VoiceOutput output = new VoiceOutput() {
        @Override
        public void send(VoiceEvent event) {
            events.add(switch (event) {
                case VoiceEvent.Ready ready -> "ready: " + ready.speech();
                case VoiceEvent.Speech speech -> "speech: " + speech.text();
                case VoiceEvent.Error error -> error.code().name();
                default -> event.type();
            });
        }

        @Override
        public void sendAudio(byte[] audio) {
            events.add("audio: " + new String(audio, StandardCharsets.UTF_8));
        }
    };

    @Test
    void a_start_speaks_the_greeting_after_ready_with_the_agents_text_to_speech_config_and_no_turn() throws Exception {
        conversation().start(start(null));

        await(() -> events.contains("audio: " + GREETING));
        assertThat(events).containsExactly("ready: true", "speech: " + GREETING, "audio: " + GREETING);
        assertThat(spokenWith).containsExactly("agent-tts");
        assertThat(submitted).as("no turn, no model call").hasValue(0);
    }

    @Test
    void a_blank_greeting_says_nothing() throws Exception {
        voiceSetting = Map.of(AgentVoiceSetting.TEXT_TO_SPEECH, "agent-tts", AgentVoiceSetting.GREETING, "  ");

        conversation().start(start(null));

        Thread.sleep(100);
        assertThat(events).containsExactly("ready: true");
        assertThat(spokenWith).isEmpty();
    }

    @Test
    void without_speech_the_greeting_is_not_said() throws Exception {
        existing = Set.of("speech-to-text");

        conversation().start(start(null));

        Thread.sleep(100);
        assertThat(events).containsExactly("ready: false");
        assertThat(spokenWith).isEmpty();
    }

    @Test
    void a_start_that_carries_a_message_lets_the_agent_open_the_conversation_instead() throws Exception {
        conversation().start(start("Wie wird das Wetter?"));

        await(() -> events.contains("turn_done"));
        assertThat(events).filteredOn(event -> event.startsWith("speech:")).containsExactly("speech: " + ANSWER);
    }

    @Test
    void an_utterance_during_the_greeting_starts_a_turn_and_the_rest_of_the_greeting_is_not_said() throws Exception {
        holdGreeting = new CountDownLatch(1);
        VoiceConversation conversation = conversation();
        conversation.start(start(null));
        greetingAsked.await();

        conversation.audio(new byte[]{1, 2, 3});
        conversation.endOfUtterance();
        await(() -> events.contains("turn_done"));
        holdGreeting.countDown();

        Thread.sleep(100);
        assertThat(submitted).hasValue(1);
        assertThat(interrupted).containsExactly(GREETING);
        assertThat(events).filteredOn(event -> event.startsWith("speech:")).containsExactly("speech: " + ANSWER);
        assertThat(events).doesNotContain("SPEECH_FAILED");
    }

    @Test
    void talking_over_the_greeting_stops_it_for_good() throws Exception {
        holdGreeting = new CountDownLatch(1);
        VoiceConversation conversation = conversation();
        conversation.start(start(null));
        greetingAsked.await();

        conversation.hush();
        conversation.resume();
        holdGreeting.countDown();

        Thread.sleep(100);
        assertThat(interrupted).containsExactly(GREETING);
        assertThat(events).containsExactly("ready: true");
    }

    @Test
    void a_greeting_that_cannot_be_spoken_is_told_once_and_the_conversation_goes_on() throws Exception {
        greetingFails = true;
        VoiceConversation conversation = conversation();
        conversation.start(start(null));
        await(() -> events.contains("SPEECH_FAILED"));

        conversation.audio(new byte[]{1, 2, 3});
        conversation.endOfUtterance();

        await(() -> events.contains("turn_done"));
        assertThat(events).filteredOn("SPEECH_FAILED"::equals).hasSize(1);
        assertThat(events).contains("speech: " + ANSWER, "done");
    }

    @Test
    void a_close_during_the_greeting_is_quiet() throws Exception {
        holdGreeting = new CountDownLatch(1);
        VoiceConversation conversation = conversation();
        conversation.start(start(null));
        greetingAsked.await();

        conversation.close("code 1001");

        await(() -> interrupted.contains(GREETING));
        holdGreeting.countDown();
        Thread.sleep(100);
        assertThat(events).as("nothing after ready, no error").containsExactly("ready: true");
    }

    private static VoiceCommand.Start start(String message) {
        return new VoiceCommand.Start(null, SESSION.value(), null, "webm", "nova", message);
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
        LlmTranscriptionGateway transcription = request -> LlmTranscriptionResult.of("Wie wird das Wetter?");
        LlmSpeechGateway speech = request -> {
            spokenWith.add(request.configName());
            if (request.text().equals(GREETING)) {
                assertThat(request.voice()).isEqualTo("nova");
                greetingAsked.countDown();
                try {
                    holdGreeting.await();
                } catch (InterruptedException e) {
                    interrupted.add(request.text());
                    throw new IllegalStateException("interrupted");
                }
                if (greetingFails) throw new IllegalStateException("speech provider down");
            }
            return new LlmSpeechResult(request.text().getBytes(StandardCharsets.UTF_8), "audio/mpeg");
        };
        LlmConfigRepository configs = (LlmConfigRepository) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[]{LlmConfigRepository.class}, (proxy, method, args) -> {
                    if (!method.getName().equals("findResolvedByName")) {
                        throw new UnsupportedOperationException(method.getName());
                    }
                    String name = (String) args[0];
                    return existing.contains(name) ? Optional.of(LlmConfig.alias(name, "behind")) : Optional.empty();
                });
        VoiceContext context = new VoiceContext(registry, null, new OwnSessionAccess(), new SessionTurnService(registry),
                new TurnFrameStream(registry), transcription, speech, configs, ScopeSupplier.local(),
                new VoiceConfig("speech-to-text", "text-to-speech", "de", 1024, VoiceConfig.MIN_CONFIDENCE));
        return new VoiceConversation(context, ScopeSupplier.local().get(), UserId.of("ann"), output);
    }

    /** The session runs on an agent whose voice map is {@link #voiceSetting}, beside an entry of another module. */
    private SessionManagement sessionManagement() {
        return (SessionManagement) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[]{SessionManagement.class}, (proxy, method, args) -> {
                    if (!method.getName().equals("findSession")) throw new UnsupportedOperationException(method.getName());
                    Map<String, Object> voice = new HashMap<>(voiceSetting);
                    voice.put("phraseAfterSilence", Map.of("enabled", false));
                    AgentDefinition agent = AgentDefinition.of("assistant", "model")
                            .withMetadata(AgentVoiceSetting.METADATA_KEY, voice);
                    return Optional.of(new ManagedSession(SESSION, UserId.of("ann"), Optional.empty(),
                            Optional.of(new SessionAgent(agent, false, Optional.empty())), Optional.empty(),
                            ManagedSession.CHAT, SessionStatus.IDLE, SessionDirectories.NONE, Instant.EPOCH, Map.of()));
                });
    }

    /** Every turn answers with one sentence and ends. */
    private TurnService turnService() {
        return (TurnService) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{TurnService.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "submit" -> {
                        TurnId id = TurnId.of("t" + submitted.incrementAndGet());
                        TurnListener listener = (TurnListener) args[1];
                        listener.listening(id, () -> { });
                        Thread.ofVirtual().start(() -> end(listener, id));
                        yield id;
                    }
                    case "findUnfinishedTurn" -> Optional.empty();
                    case "cancel" -> null;
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "equals" -> proxy == args[0];
                    case "toString" -> "TurnService of the test";
                    default -> throw new UnsupportedOperationException(method.getName());
                });
    }

    private void end(TurnListener listener, TurnId id) {
        listener.delta(new TurnDelta(TurnDelta.Kind.TEXT, SESSION, id, Optional.empty(), ANSWER));
        listener.event(TurnEvent.of(SESSION, Optional.of(id), Optional.empty(),
                new SessionStreamEvent.Done(TurnStatus.COMPLETED, ANSWER, Optional.empty(), Optional.empty())));
        listener.ended(new Turn(id, Optional.empty(), SESSION, null, TurnStatus.COMPLETED, List.of(), Optional.empty(),
                Optional.empty()));
    }

    /** The caller's own session. */
    private static final class OwnSessionAccess extends SessionAccess {

        OwnSessionAccess() {
            super(null, null);
        }

        @Override
        public ManagedSession require(SessionId sessionId, UserId caller, AccessAction action) {
            return new ManagedSession(sessionId, caller, Optional.empty(), Optional.empty(), Optional.empty(),
                    ManagedSession.CHAT, SessionStatus.IDLE, SessionDirectories.NONE, Instant.EPOCH, Map.of());
        }
    }
}
