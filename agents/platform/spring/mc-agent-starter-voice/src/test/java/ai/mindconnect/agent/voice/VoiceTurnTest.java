package ai.mindconnect.agent.voice;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.ContentPart;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.session.domain.SessionStreamEvent;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnDelta;
import ai.mindconnect.agent.session.domain.TurnEvent;
import ai.mindconnect.agent.session.domain.TurnRequest;
import ai.mindconnect.agent.session.domain.TurnStatus;
import ai.mindconnect.agent.session.port.in.TurnListener;
import ai.mindconnect.agent.session.port.in.TurnService;
import ai.mindconnect.agent.voice.protocol.VoiceEvent;
import ai.mindconnect.agentrest.service.SessionTurns;
import ai.mindconnect.agentrest.service.TurnFrameStream;
import ai.mindconnect.llm.gateway.domain.LlmSpeechGatewayRequest;
import ai.mindconnect.llm.gateway.domain.LlmTranscriptionGatewayRequest;
import ai.mindconnect.llm.gateway.port.in.LlmSpeechGateway;
import ai.mindconnect.llm.gateway.port.in.LlmTranscriptionGateway;
import ai.mindconnect.llm.model.domain.LlmSpeechResult;
import ai.mindconnect.llm.model.domain.LlmTranscriptionResult;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * A voice turn runs as a turn of the session, started and read like the REST chat endpoint's: what
 * was said is submitted, the answer's tokens go out as they come, each finished sentence is spoken,
 * and the turn ends with the whole answer — or with the reason it could not be answered here.
 */
class VoiceTurnTest {

    private static final SessionId SESSION = SessionId.of("s1");
    private static final TurnId TURN = TurnId.of("t1");

    private final List<String> events = new ArrayList<>();
    private final List<TurnRequest> submitted = new ArrayList<>();
    private final List<LlmSpeechGatewayRequest> spoken = new ArrayList<>();
    private final List<LlmTranscriptionGatewayRequest> transcribed = new ArrayList<>();
    private final List<TurnId> cancelledTurns = new ArrayList<>();

    private final VoiceOutput output = new VoiceOutput() {
        @Override
        public void send(VoiceEvent event) {
            events.add(event.type() + ": " + describe(event));
        }

        @Override
        public void sendAudio(byte[] audio) {
            events.add("audio: " + new String(audio, StandardCharsets.UTF_8));
        }
    };

    @Test
    void a_text_turn_streams_the_answer_speaks_it_by_sentence_and_ends_with_the_whole_answer() {
        VoiceTurn turn = turn(VoiceTurn.Input.ofText("Hallo"), true, listener -> {
            listener.delta(delta("Guten Mor"));
            listener.delta(delta("gen! Wie war dein Tag?"));
            listener.event(done("Guten Morgen! Wie war dein Tag?"));
            listener.ended(stood(TurnStatus.COMPLETED));
        });

        turn.run();

        assertThat(submitted).extracting(TurnRequest::sessionId).containsExactly(SESSION);
        assertThat(submitted.getFirst().input()).containsExactly(new ContentPart.Text("Hallo"));
        assertThat(spoken).extracting(LlmSpeechGatewayRequest::configName).containsOnly("text-to-speech");
        assertThat(events).containsExactly(
                "agent.token: Guten Mor",
                "agent.token: gen! Wie war dein Tag?",
                "speech: 1 Guten Morgen!",
                "audio: Guten Morgen!",
                "speech: 2 Wie war dein Tag?",
                "audio: Wie war dein Tag?",
                "agent.done: Guten Morgen! Wie war dein Tag?",
                "turn.done: ");
    }

    @Test
    void a_recording_is_transcribed_with_the_speech_to_text_config_and_its_transcript_is_submitted() {
        VoiceTurn turn = turn(VoiceTurn.Input.ofAudio("audio".getBytes(StandardCharsets.UTF_8), "wav"), false,
                listener -> {
                    listener.event(done("Schön."));
                    listener.ended(stood(TurnStatus.COMPLETED));
                });

        turn.run();

        assertThat(transcribed).singleElement().satisfies(request -> {
            assertThat(request.configName()).isEqualTo("speech-to-text");
            assertThat(request.filename()).isEqualTo("speech.wav");
            assertThat(request.language()).isEqualTo("de");
        });
        assertThat(submitted.getFirst().input()).containsExactly(new ContentPart.Text("Ich war im Park."));
        assertThat(spoken).as("no speech config, no speech").isEmpty();
        assertThat(events).containsExactly("transcript: Ich war im Park.", "agent.done: Schön.", "turn.done: ");
    }

    @Test
    void a_turn_that_waits_for_an_answer_ends_with_approval_required() {
        VoiceTurn turn = turn(VoiceTurn.Input.ofText("Lösch alles"), true, listener -> {
            listener.event(TurnEvent.of(SESSION, Optional.of(TURN), Optional.empty(), new SessionStreamEvent.Waiting()));
            listener.waiting(stood(TurnStatus.INTERRUPTED));
        });

        turn.run();

        assertThat(events).hasSize(2);
        assertThat(events.getFirst()).startsWith("error: approval-required");
        assertThat(events.getLast()).isEqualTo("turn.done: ");
    }

    @Test
    void cancelling_after_a_turn_that_waits_cancels_it_so_the_next_turn_is_not_held_back() {
        VoiceTurn turn = turn(VoiceTurn.Input.ofText("Lösch alles"), false,
                listener -> listener.waiting(stood(TurnStatus.INTERRUPTED)));
        turn.run();

        turn.cancel();

        assertThat(cancelledTurns).containsExactly(TURN);
    }

    @Test
    void cancelling_after_a_turn_that_ended_cancels_nothing() {
        VoiceTurn turn = turn(VoiceTurn.Input.ofText("Hallo"), false, listener -> {
            listener.event(done("Hallo!"));
            listener.ended(stood(TurnStatus.COMPLETED));
        });
        turn.run();

        turn.cancel();

        assertThat(cancelledTurns).as("another client's turn in the session is not ours to stop").isEmpty();
    }

    /** A turn whose runtime tells {@code script} to the listener the stream hands it, as the turn runs. */
    private VoiceTurn turn(VoiceTurn.Input input, boolean speak, Consumer<TurnListener> script) {
        DefaultPluginRegistry registry = new DefaultPluginRegistry();
        registry.provide(TurnService.class, () -> turnService(script));
        LlmTranscriptionGateway transcription = request -> {
            transcribed.add(request);
            return LlmTranscriptionResult.of("Ich war im Park.");
        };
        LlmSpeechGateway speech = request -> {
            spoken.add(request);
            return new LlmSpeechResult(request.text().getBytes(StandardCharsets.UTF_8), "audio/mpeg");
        };
        VoicePorts ports = new VoicePorts(registry, null, null, new SessionTurns(registry),
                new TurnFrameStream(registry), transcription, speech, null, ScopeSupplier.local(),
                new VoiceSettings("speech-to-text", "text-to-speech", "de", 1024));
        return new VoiceTurn(ports, SESSION, input, "de", null, speak, output);
    }

    /**
     * Only what a voice turn calls: submit, which runs the script, and the cancel of the session's
     * unfinished turn; anything else is a mistake of the test.
     */
    private TurnService turnService(Consumer<TurnListener> script) {
        return (TurnService) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{TurnService.class},
                (proxy, method, args) -> {
                    if (method.getDeclaringClass() == Object.class) {
                        return switch (method.getName()) {
                            case "hashCode" -> System.identityHashCode(proxy);
                            case "equals" -> proxy == args[0];
                            default -> "TurnService of the test";
                        };
                    }
                    switch (method.getName()) {
                        case "findUnfinishedTurn" -> {
                            return Optional.of(stood(TurnStatus.INTERRUPTED));
                        }
                        case "cancel" -> {
                            cancelledTurns.add((TurnId) args[0]);
                            return null;
                        }
                        case "submit" -> { }
                        default -> throw new UnsupportedOperationException(method.getName());
                    }
                    submitted.add((TurnRequest) args[0]);
                    TurnListener listener = (TurnListener) args[1];
                    listener.listening(TURN, () -> { });
                    script.accept(listener);
                    return TURN;
                });
    }

    private static TurnDelta delta(String text) {
        return new TurnDelta(TurnDelta.Kind.TEXT, SESSION, TURN, Optional.empty(), text);
    }

    private static TurnEvent done(String text) {
        return TurnEvent.of(SESSION, Optional.of(TURN), Optional.empty(),
                new SessionStreamEvent.Done(TurnStatus.COMPLETED, text, Optional.empty(), Optional.empty()));
    }

    private static Turn stood(TurnStatus status) {
        return new Turn(TURN, Optional.empty(), SESSION, null, status, List.of(), Optional.empty(), Optional.empty());
    }

    private static String describe(VoiceEvent event) {
        return switch (event) {
            case VoiceEvent.Token token -> token.text();
            case VoiceEvent.Speech speech -> speech.seq() + " " + speech.text();
            case VoiceEvent.Reply reply -> reply.text();
            case VoiceEvent.Transcript transcript -> transcript.text();
            case VoiceEvent.Error error -> error.code() + " " + error.message();
            default -> "";
        };
    }
}
