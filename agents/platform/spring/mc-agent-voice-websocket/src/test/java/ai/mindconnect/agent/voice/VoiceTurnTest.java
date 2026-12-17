package ai.mindconnect.agent.voice;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.ContentPart;
import ai.mindconnect.agent.loop.domain.StreamEvent;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnStreamEvent;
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
import ai.mindconnect.agent.api.rest.controller.TurnFrameStream;
import ai.mindconnect.agent.plugin.llm.AgentVoiceSetting;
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
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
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
    private static final TurnId TYPED = TurnId.of("typed");

    private final List<String> events = new CopyOnWriteArrayList<>();
    private final List<TurnRequest> submitted = new ArrayList<>();
    private final List<LlmSpeechGatewayRequest> spoken = new CopyOnWriteArrayList<>();
    /** How sure the transcription says it is; {@code null} for a model that says nothing. */
    private volatile Double confidence;
    private final List<LlmTranscriptionGatewayRequest> transcribed = new ArrayList<>();
    private final List<TurnId> cancelledTurns = new CopyOnWriteArrayList<>();
    /** The session's turn that has not ended, as the runtime tells it; the voice turn's own by default. */
    private Turn unfinished = stood(TurnStatus.RUNNING);
    /** The voice turn as it stands when it is looked up. */
    private Turn current;
    /** A sentence the speech provider fails on. */
    private String unspeakable;
    /** Runs in each speech call with its text, before it answers; a test may hold a call here. */
    private Consumer<String> beforeSpeech = text -> { };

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
        VoiceTurn turn = turn(VoiceInput.ofText("Hallo"), true, listener -> {
            listener.onDelta(delta("Guten Mor"));
            listener.onDelta(delta("gen! Wie war dein Tag?"));
            listener.onEvent(done("Guten Morgen! Wie war dein Tag?"));
            listener.onEnded(stood(TurnStatus.COMPLETED));
        });

        turn.run();

        assertThat(submitted).extracting(TurnRequest::sessionId).containsExactly(SESSION);
        assertThat(submitted.getFirst().input()).containsExactly(new ContentPart.Text("Hallo"));
        assertThat(spoken).extracting(LlmSpeechGatewayRequest::configName).containsOnly("text-to-speech");
        assertThat(events).containsExactly(
                "token: Guten Mor",
                "token: gen! Wie war dein Tag?",
                "speech: 1 Guten Morgen!",
                "audio: Guten Morgen!",
                "speech: 2 Wie war dein Tag?",
                "audio: Wie war dein Tag?",
                "done: Guten Morgen! Wie war dein Tag? completed",
                "turn_done: ");
    }

    @Test
    void what_the_agent_writes_before_a_tool_call_is_spoken_before_the_tools_result_and_only_once() {
        String before = "Ich suche kurz im Internet.";
        CountDownLatch spokenDuringTool = new CountDownLatch(1);
        VoiceTurn turn = turn(VoiceInput.ofText("Wetter?"), true, listener -> Thread.ofVirtual().start(() -> {
            listener.onDelta(delta(before));
            listener.onEvent(event(new TurnStreamEvent.ToolCallStarted("c1", "web_search", Map.of())));
            // The tool runs until the sentence is spoken, for at most a few seconds; the turn ends either way.
            for (int i = 0; i < 300 && !events.contains("speech: 1 " + before); i++) {
                try {
                    Thread.sleep(10);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
            if (events.contains("speech: 1 " + before)) spokenDuringTool.countDown();
            listener.onEvent(event(new TurnStreamEvent.ToolCallResult("c1", "web_search", "Sonne", Optional.empty())));
            listener.onDelta(delta("Es scheint die Sonne."));
            listener.onEvent(done(before + "Es scheint die Sonne."));
            listener.onEnded(stood(TurnStatus.COMPLETED));
        }));

        turn.run();

        assertThat(spokenDuringTool.getCount()).as("spoken while the tool ran").isZero();
        assertThat(spoken).extracting(LlmSpeechGatewayRequest::text)
                .containsExactly(before, "Es scheint die Sonne.");
    }

    @Test
    void the_next_sentence_is_synthesized_while_the_one_before_is_still_on_its_way_and_they_go_out_in_order() {
        CountDownLatch secondAsked = new CountDownLatch(1);
        AtomicBoolean overlapped = new AtomicBoolean();
        beforeSpeech = text -> {
            if (text.startsWith("Zweitens")) secondAsked.countDown();
            else overlapped.set(await(secondAsked));
        };
        VoiceTurn turn = turn(VoiceInput.ofText("Hallo"), true, listener -> {
            listener.onDelta(delta("Erstens dauert das. Zweitens geht es schnell."));
            listener.onEvent(done("Erstens dauert das. Zweitens geht es schnell."));
            listener.onEnded(stood(TurnStatus.COMPLETED));
        });

        turn.run();

        assertThat(overlapped).as("the second call started before the first returned").isTrue();
        assertThat(events).containsExactly(
                "token: Erstens dauert das. Zweitens geht es schnell.",
                "speech: 1 Erstens dauert das.",
                "audio: Erstens dauert das.",
                "speech: 2 Zweitens geht es schnell.",
                "audio: Zweitens geht es schnell.",
                "done: Erstens dauert das. Zweitens geht es schnell. completed",
                "turn_done: ");
    }

    @Test
    void a_turn_cancelled_while_its_speech_is_on_its_way_sends_no_speech_afterwards() throws Exception {
        CountDownLatch firstAsked = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        beforeSpeech = text -> {
            firstAsked.countDown();
            await(release);
        };
        VoiceTurn turn = turn(VoiceInput.ofText("Hallo"), true, listener -> {
            listener.onDelta(delta("Erstens dauert das. Zweitens geht es schnell."));
            listener.onEvent(done("Erstens dauert das. Zweitens geht es schnell."));
            listener.onEnded(stood(TurnStatus.COMPLETED));
        });
        Thread running = Thread.ofVirtual().start(turn);

        assertThat(await(firstAsked)).isTrue();
        turn.cancel("test");
        release.countDown();
        running.join(5000);
        Thread.sleep(100);

        assertThat(running.isAlive()).isFalse();
        assertThat(events).noneMatch(event -> event.startsWith("speech:") || event.startsWith("audio:"));
    }

    @Test
    void a_hush_drops_what_is_to_come_and_what_follows_the_steering_is_spoken() throws Exception {
        CountDownLatch asked = new CountDownLatch(1);
        CountDownLatch hushed = new CountDownLatch(1);
        beforeSpeech = text -> {
            asked.countDown();
            if (text.startsWith("Das")) await(hushed);
        };
        VoiceTurn turn = turn(VoiceInput.ofText("Erzähl"), true, listener -> Thread.ofVirtual().start(() -> {
            listener.onDelta(delta("Das ist der erste Satz. Das ist der zweite Satz. Das ist"));
            await(hushed);
            listener.onDelta(delta(" noch der alte Gedanke. "));
            listener.onEvent(event(new SessionStreamEvent.Steered("m1", "Lieber kürzer")));
            listener.onDelta(delta("Gut, dann kürzer."));
            listener.onEvent(done("Gut, dann kürzer."));
            listener.onEnded(stood(TurnStatus.COMPLETED));
        }));
        Thread running = Thread.ofVirtual().start(turn);

        assertThat(await(asked)).isTrue();
        turn.hush();
        hushed.countDown();
        running.join(5000);

        assertThat(events).filteredOn(event -> event.startsWith("speech:"))
                .containsExactly("speech: 1 Gut, dann kürzer.");
    }

    @Test
    void a_resume_after_a_hush_that_came_to_nothing_speaks_the_text_that_arrives_from_then_on() throws Exception {
        CountDownLatch asked = new CountDownLatch(1);
        CountDownLatch hushed = new CountDownLatch(1);
        CountDownLatch resumed = new CountDownLatch(1);
        beforeSpeech = text -> {
            asked.countDown();
            if (text.startsWith("Das")) await(hushed);
        };
        VoiceTurn turn = turn(VoiceInput.ofText("Erzähl"), true, listener -> Thread.ofVirtual().start(() -> {
            listener.onDelta(delta("Das ist der erste Satz. Ein halber"));
            await(hushed);
            listener.onDelta(delta(" Gedanke, ungehört"));
            await(resumed);
            listener.onDelta(delta(" Und weiter geht es."));
            listener.onEvent(done("Und weiter geht es."));
            listener.onEnded(stood(TurnStatus.COMPLETED));
        }));
        Thread running = Thread.ofVirtual().start(turn);

        assertThat(await(asked)).isTrue();
        turn.hush();
        hushed.countDown();
        Thread.sleep(100);
        turn.resume();
        resumed.countDown();
        running.join(5000);

        assertThat(events).as("what the hush dropped stays dropped").filteredOn(event -> event.startsWith("speech:"))
                .containsExactly("speech: 1 Und weiter geht es.");
    }

    /** Waits for {@code latch} a few seconds at most; whether it opened. */
    private static boolean await(CountDownLatch latch) {
        try {
            return latch.await(2, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    @Test
    void a_recording_is_transcribed_with_the_speech_to_text_config_and_its_transcript_is_submitted() {
        VoiceTurn turn = turn(VoiceInput.ofAudio("audio".getBytes(StandardCharsets.UTF_8), "wav"), false,
                listener -> {
                    listener.onEvent(done("Schön."));
                    listener.onEnded(stood(TurnStatus.COMPLETED));
                });

        turn.run();

        assertThat(transcribed).singleElement().satisfies(request -> {
            assertThat(request.configName()).isEqualTo("speech-to-text");
            assertThat(request.filename()).isEqualTo("speech.wav");
            assertThat(request.language()).isEqualTo("de");
        });
        assertThat(submitted.getFirst().input()).containsExactly(new ContentPart.Text("Ich war im Park."));
        assertThat(spoken).as("no speech config, no speech").isEmpty();
        assertThat(events).containsExactly("transcript: Ich war im Park.", "done: Schön. completed", "turn_done: ");
    }

    @Test
    void a_turn_that_waits_for_an_answer_ends_incomplete_with_what_it_asks() {
        VoiceTurn turn = turn(VoiceInput.ofText("Lösch alles"), true, listener -> {
            listener.onEvent(TurnEvent.of(SESSION, Optional.of(TURN), Optional.empty(), new SessionStreamEvent.Waiting()));
            listener.onWaiting(stood(TurnStatus.INTERRUPTED));
        });

        turn.run();

        assertThat(events).containsExactly("incomplete: t1 0", "turn_done: ");
    }

    @Test
    void cancelling_after_a_turn_that_waits_cancels_it_so_the_next_turn_is_not_held_back() {
        VoiceTurn turn = turn(VoiceInput.ofText("Lösch alles"), false,
                listener -> listener.onWaiting(stood(TurnStatus.INTERRUPTED)));
        turn.run();
        current = stood(TurnStatus.INTERRUPTED);

        turn.cancel("test");

        assertThat(cancelledTurns).containsExactly(TURN);
    }

    @Test
    void cancelling_after_a_turn_that_ended_cancels_nothing() {
        VoiceTurn turn = turn(VoiceInput.ofText("Hallo"), false, listener -> {
            listener.onEvent(done("Hallo!"));
            listener.onEnded(stood(TurnStatus.COMPLETED));
        });
        turn.run();

        turn.cancel("test");

        assertThat(cancelledTurns).as("another client's turn in the session is not ours to stop").isEmpty();
    }

    @Test
    void a_turn_in_line_behind_a_typed_turn_says_so_and_cancel_stops_the_voice_turn_not_the_typed_one()
            throws InterruptedException {
        unfinished = new Turn(TYPED, Optional.empty(), SESSION, null, TurnStatus.RUNNING, List.of(), Optional.empty(),
                Optional.empty());
        VoiceTurn turn = turn(VoiceInput.ofText("Und weiter?"), false, listener -> { });
        Thread running = Thread.ofVirtual().start(turn);
        awaitEvent("queued: t1");

        turn.cancel("test");
        running.join(5_000);

        assertThat(running.isAlive()).isFalse();
        assertThat(cancelledTurns).as("the typed turn ahead is not the voice conversation's")
                .containsExactly(TURN);
    }

    @Test
    void cancelling_after_a_waiting_turn_was_answered_in_the_typed_chat_cancels_nothing() {
        VoiceTurn turn = turn(VoiceInput.ofText("Lösch alles"), false,
                listener -> listener.onWaiting(stood(TurnStatus.INTERRUPTED)));
        turn.run();
        current = stood(TurnStatus.RUNNING);

        turn.cancel("test");

        assertThat(cancelledTurns).as("the turn goes on as the typed chat's").isEmpty();
    }

    @Test
    void a_sentence_that_cannot_be_spoken_is_reported_and_the_turn_goes_on_to_its_end() {
        unspeakable = "Guten Morgen!";
        VoiceTurn turn = turn(VoiceInput.ofText("Hallo"), true, listener -> {
            listener.onDelta(delta("Guten Morgen! Wie war dein Tag?"));
            listener.onEvent(done("Guten Morgen! Wie war dein Tag?"));
            listener.onEnded(stood(TurnStatus.COMPLETED));
        });

        turn.run();

        assertThat(events).hasSize(6);
        assertThat(events.get(1)).startsWith("error: SPEECH_FAILED").contains("Guten Morgen!");
        assertThat(events).containsSubsequence(
                "token: Guten Morgen! Wie war dein Tag?",
                "speech: 1 Wie war dein Tag?",
                "audio: Wie war dein Tag?",
                "done: Guten Morgen! Wie war dein Tag? completed",
                "turn_done: ");
    }

    @Test
    void a_recording_the_transcription_is_unsure_of_is_nothing_heard_and_starts_no_turn() {
        confidence = 0.1;
        VoiceTurn turn = turn(VoiceInput.ofAudio("noise".getBytes(StandardCharsets.UTF_8), "wav"), false,
                listener -> listener.onEnded(stood(TurnStatus.COMPLETED)));

        turn.run();

        assertThat(submitted).isEmpty();
        assertThat(events).containsExactly("error: NOTHING_HEARD Nothing was heard in the recording", "turn_done: ");
    }

    @Test
    void a_turn_that_heard_nothing_has_ended_so_the_next_utterance_replaces_no_running_turn() {
        confidence = 0.1;
        VoiceTurn turn = turn(VoiceInput.ofAudio("noise".getBytes(StandardCharsets.UTF_8), "wav"), false,
                listener -> listener.onEnded(stood(TurnStatus.COMPLETED)));

        turn.run();

        assertThat(turn.unfinished()).isFalse();
        assertThat(turn.running()).isFalse();
    }

    @Test
    void a_recording_the_transcription_is_sure_enough_of_is_submitted() {
        confidence = VoiceConfig.MIN_CONFIDENCE;
        VoiceTurn turn = turn(VoiceInput.ofAudio("audio".getBytes(StandardCharsets.UTF_8), "wav"), false,
                listener -> {
                    listener.onEvent(done("Schön."));
                    listener.onEnded(stood(TurnStatus.COMPLETED));
                });

        turn.run();

        assertThat(submitted).hasSize(1);
    }

    @Test
    void the_submitted_request_says_the_turn_came_by_voice_and_in_which_language() {
        VoiceTurn turn = turn(VoiceInput.ofText("Hallo"), false, listener -> {
            listener.onEvent(done("Hallo!"));
            listener.onEnded(stood(TurnStatus.COMPLETED));
        });

        turn.run();

        assertThat(submitted.getFirst().metadata())
                .containsEntry(VoiceTurnMetadata.INPUT_MODE, VoiceTurnMetadata.VOICE)
                .containsEntry(VoiceTurnMetadata.LANGUAGE, "de");
        assertThat(VoiceTurnMetadata.isSpoken(submitted.getFirst().metadata())).isTrue();
        assertThat(VoiceTurnMetadata.isSpoken(Map.of())).isFalse();
    }

    private void awaitEvent(String event) throws InterruptedException {
        for (int i = 0; i < 500 && !events.contains(event); i++) {
            Thread.sleep(10);
        }
        assertThat(events).contains(event);
    }

    /** A turn whose runtime tells {@code script} to the listener the stream hands it, as the turn runs. */
    private VoiceTurn turn(VoiceInput input, boolean speak, Consumer<TurnListener> script) {
        DefaultPluginRegistry registry = new DefaultPluginRegistry();
        registry.provide(TurnService.class, () -> turnService(script));
        LlmTranscriptionGateway transcription = request -> {
            transcribed.add(request);
            return LlmTranscriptionResult.of("Ich war im Park.").withConfidence(confidence);
        };
        LlmSpeechGateway speech = request -> {
            beforeSpeech.accept(request.text());
            if (request.text().equals(unspeakable)) throw new IllegalStateException("speech provider down");
            spoken.add(request);
            return new LlmSpeechResult(request.text().getBytes(StandardCharsets.UTF_8), "audio/mpeg");
        };
        VoiceContext context = new VoiceContext(registry, TestSessionHandles.runtime(registry),
                new TurnFrameStream(registry), transcription, speech, null, ScopeSupplier.local(),
                new VoiceConfig("speech-to-text", "text-to-speech", "de", 1024, VoiceConfig.MIN_CONFIDENCE));
        return new VoiceTurn(context, TestSessionHandles.handle(registry, SESSION), input, "de", null,
                new AgentVoiceSetting("speech-to-text", speak ? "text-to-speech" : null, null),
                new VoiceTurnTally("#1", output));
    }

    /**
     * Only what a voice turn calls: submit, which runs the script, the session's unfinished turn, the
     * turn as it stands, what the session asks, and the cancel of one turn by its id; anything else is a
     * mistake of the test.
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
                            return Optional.of(unfinished);
                        }
                        case "findTurn" -> {
                            return Optional.ofNullable(current);
                        }
                        case "getOpenInterruptions" -> {
                            return List.of();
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
                    listener.onListening(TURN, () -> { });
                    script.accept(listener);
                    return TURN;
                });
    }

    private static TurnDelta delta(String text) {
        return new TurnDelta(TurnDelta.Kind.TEXT, SESSION, TURN, Optional.empty(), text);
    }

    private static TurnEvent event(StreamEvent event) {
        return TurnEvent.of(SESSION, Optional.of(TURN), Optional.empty(), event);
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
            case VoiceEvent.Speech speech -> speech.sequence() + " " + speech.text();
            case VoiceEvent.Done done -> done.text() + " " + done.status();
            case VoiceEvent.Incomplete incomplete -> incomplete.turnId() + " " + incomplete.interruptions().size();
            case VoiceEvent.Queued queued -> queued.turnId();
            case VoiceEvent.Transcript transcript -> transcript.text();
            case VoiceEvent.Error error -> error.code() + " " + error.message();
            default -> "";
        };
    }
}
