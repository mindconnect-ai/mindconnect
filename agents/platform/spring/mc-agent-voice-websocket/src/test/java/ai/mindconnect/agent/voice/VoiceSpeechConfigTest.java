package ai.mindconnect.agent.voice;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.api.rest.service.TurnFrameStream;
import ai.mindconnect.agent.api.service.AgentSpeechConfig;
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
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * A voice conversation transcribes and speaks with the configs the session's agent names under
 * {@code voice.speechToText} and {@code voice.textToSpeech}; what it leaves out, or names but does not
 * exist, is the server's default. Found again for every turn, so a session switched to another agent
 * speaks as that one.
 */
class VoiceSpeechConfigTest {

    private static final SessionId SESSION = SessionId.of("s1");

    private final List<String> events = new CopyOnWriteArrayList<>();
    private final List<String> transcribedWith = new CopyOnWriteArrayList<>();
    private final List<String> spokenWith = new CopyOnWriteArrayList<>();
    private final AtomicInteger submitted = new AtomicInteger();
    private volatile Set<String> existing = Set.of("speech-to-text", "text-to-speech", "agent-stt", "agent-tts");
    private volatile Map<String, Object> voiceSetting = Map.of();

    private final VoiceOutput output = new VoiceOutput() {
        @Override
        public void send(VoiceEvent event) {
            events.add(switch (event) {
                case VoiceEvent.Ready ready -> "ready: " + ready.speech();
                case VoiceEvent.Error error -> error.code().name();
                default -> event.type();
            });
        }

        @Override
        public void sendAudio(byte[] audio) {
        }
    };

    @Test
    void the_agents_configs_transcribe_and_speak() throws Exception {
        voiceSetting = Map.of(AgentSpeechConfig.SPEECH_TO_TEXT, "agent-stt", AgentSpeechConfig.TEXT_TO_SPEECH, "agent-tts");

        talk();

        assertThat(events).contains("ready: true");
        assertThat(transcribedWith).containsExactly("agent-stt");
        assertThat(spokenWith).isNotEmpty().allMatch("agent-tts"::equals);
    }

    @Test
    void an_agent_that_names_none_uses_the_servers_defaults() throws Exception {
        talk();

        assertThat(transcribedWith).containsExactly("speech-to-text");
        assertThat(spokenWith).isNotEmpty().allMatch("text-to-speech"::equals);
    }

    @Test
    void a_config_the_agent_names_that_does_not_exist_is_the_default_and_the_conversation_goes_on() throws Exception {
        voiceSetting = Map.of(AgentSpeechConfig.SPEECH_TO_TEXT, "deleted-stt", AgentSpeechConfig.TEXT_TO_SPEECH, "deleted-tts");

        talk();

        assertThat(events).contains("ready: true").doesNotContain("TURN_FAILED");
        assertThat(transcribedWith).containsExactly("speech-to-text");
        assertThat(spokenWith).isNotEmpty().allMatch("text-to-speech"::equals);
    }

    @Test
    void without_a_text_to_speech_config_to_fall_back_on_answers_stay_text() throws Exception {
        voiceSetting = Map.of(AgentSpeechConfig.TEXT_TO_SPEECH, "deleted-tts");
        existing = Set.of("speech-to-text");

        talk();

        assertThat(events).contains("ready: false", "done").doesNotContain("speech");
        assertThat(spokenWith).isEmpty();
    }

    @Test
    void a_session_switched_to_another_agent_speaks_as_that_one_from_the_next_turn() throws Exception {
        VoiceConversation conversation = talk();
        voiceSetting = Map.of(AgentSpeechConfig.SPEECH_TO_TEXT, "agent-stt", AgentSpeechConfig.TEXT_TO_SPEECH, "agent-tts");
        spokenWith.clear();

        conversation.audio(new byte[]{1, 2, 3});
        conversation.endOfUtterance();

        await(() -> submitted.get() == 2 && events.stream().filter("turn_done"::equals).count() == 2);
        assertThat(transcribedWith).containsExactly("speech-to-text", "agent-stt");
        assertThat(spokenWith).isNotEmpty().allMatch("agent-tts"::equals);
    }

    /** Opens the conversation and says one utterance, whose turn answers with a sentence. */
    private VoiceConversation talk() throws InterruptedException {
        VoiceConversation conversation = conversation();
        conversation.start(new VoiceCommand.Start(null, SESSION.value(), null, "webm", null, null));
        conversation.audio(new byte[]{1, 2, 3});
        conversation.endOfUtterance();
        await(() -> events.contains("turn_done"));
        return conversation;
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
        LlmTranscriptionGateway transcription = request -> {
            transcribedWith.add(request.configName());
            return LlmTranscriptionResult.of("Wie wird das Wetter?");
        };
        LlmSpeechGateway speech = request -> {
            spokenWith.add(request.configName());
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

    /** The session runs on an agent whose voice map is {@link #voiceSetting}, as it is at the time of asking. */
    private SessionManagement sessionManagement() {
        return (SessionManagement) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[]{SessionManagement.class}, (proxy, method, args) -> {
                    if (!method.getName().equals("findSession")) throw new UnsupportedOperationException(method.getName());
                    AgentDefinition agent = AgentDefinition.of("assistant", "model")
                            .withMetadata(AgentSpeechConfig.METADATA_KEY, voiceSetting);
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
                        Thread.ofVirtual().start(() -> end(listener, id, "Morgen scheint die Sonne."));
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

    private void end(TurnListener listener, TurnId id, String text) {
        listener.delta(new TurnDelta(TurnDelta.Kind.TEXT, SESSION, id, Optional.empty(), text));
        listener.event(TurnEvent.of(SESSION, Optional.of(id), Optional.empty(),
                new SessionStreamEvent.Done(TurnStatus.COMPLETED, text, Optional.empty(), Optional.empty())));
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
