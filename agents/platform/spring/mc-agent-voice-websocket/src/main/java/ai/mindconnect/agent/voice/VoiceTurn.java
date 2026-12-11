package ai.mindconnect.agent.voice;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.ContentPart;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnRequest;
import ai.mindconnect.agent.session.port.in.Subscription;
import ai.mindconnect.agent.session.port.in.TurnService;
import ai.mindconnect.agent.voice.protocol.VoiceEvent;
import ai.mindconnect.agent.voice.protocol.VoiceEvent.Error.Code;
import ai.mindconnect.agentrest.dto.InterruptionJson;
import ai.mindconnect.agentrest.service.TurnFrameStream;
import ai.mindconnect.agentrest.stream.TurnFrame;
import ai.mindconnect.llm.gateway.domain.LlmSpeechGatewayRequest;
import ai.mindconnect.llm.gateway.domain.LlmTranscriptionGatewayRequest;
import ai.mindconnect.llm.model.domain.LlmSpeechResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.Set;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;

/**
 * One exchange: what the caller said (audio or text) goes to the agent as a
 * turn of the session, the answer streams back as tokens, and each finished
 * sentence is spoken while the agent writes on. The turn is started and read
 * like the REST chat endpoint's ({@link TurnFrameStream}); its frames arrive on
 * the runtime's threads, speaking happens on the turn's own, so a slow speech
 * call never holds up the agent.
 */
final class VoiceTurn implements Runnable {

    private static final Logger log = LoggerFactory.getLogger(VoiceTurn.class);
    /** Put into the sentence queue once the agent is done; the speaker stops there. */
    private static final String END = "\u0000end";
    /**
     * Frames after which the answer's text pauses — for a tool, a sub-agent, or a question to the user —
     * so what it wrote so far is a finished utterance and is spoken now, not once the agent writes on.
     */
    private static final Set<String> PAUSES = Set.of("tool_call_started", "sub_agent_started",
            "interruption_requested");

    /** What the caller said: recorded audio, or typed text. */
    record Input(byte[] audio, String filename, String contentType, String text) {

        static Input ofAudio(byte[] audio, String format) {
            String extension = format == null || format.isBlank() ? "webm" : format;
            return new Input(audio, "speech." + extension, "audio/" + extension, null);
        }

        static Input ofText(String text) {
            return new Input(null, null, null, text);
        }
    }

    private final VoiceContext context;
    private final SessionId sessionId;
    private final Input input;
    private final String language;
    private final String voice;
    private final boolean speak;
    private final VoiceOutput output;
    private final SentenceSplitter splitter = new SentenceSplitter();
    private final BlockingQueue<String> sentences = new LinkedBlockingQueue<>();
    private volatile Subscription following;
    private volatile TurnId turnId;
    private volatile boolean cancelled;
    private volatile TurnFrame done;
    private volatile boolean asked;
    private volatile boolean ended;
    private volatile String failure;
    private int seq;

    VoiceTurn(VoiceContext context, SessionId sessionId, Input input, String language, String voice, boolean speak,
              VoiceOutput output) {
        this.context = context;
        this.sessionId = sessionId;
        this.input = input;
        this.language = language;
        this.voice = voice;
        this.speak = speak;
        this.output = output;
    }

    @Override
    public void run() {
        try {
            String message = input.text() != null ? input.text() : transcribe();
            if (cancelled) return;
            if (message == null || message.isBlank()) {
                output.send(new VoiceEvent.Error(Code.NOTHING_HEARD, "Nothing was heard in the recording"));
                output.send(new VoiceEvent.TurnDone());
                return;
            }
            TurnRequest request = request(message);
            following = context.frameStream().stream(listener -> turnId = context.sessionTurns().submit(request,
                    listener), new Sink());
            if (cancelled) {
                // Cancelled while the turn was being submitted: cancel() found nothing to stop yet.
                stopTurn();
                return;
            }
            tellIfQueued();
            speakSentences();
            if (cancelled) return;
            finish();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (RuntimeException e) {
            if (cancelled) return;
            log.warn("Voice turn in session {} failed: {}", sessionId, e.getMessage(), e);
            output.send(new VoiceEvent.Error(Code.TURN_FAILED, e.getMessage()));
            output.send(new VoiceEvent.TurnDone());
        }
    }

    /** What was said, as the session's turn marked as one that came by voice ({@link VoiceTurnMetadata}). */
    private TurnRequest request(String message) {
        TurnRequest request = TurnRequest.of(sessionId, List.of(new ContentPart.Text(message)))
                .withMetadata(VoiceTurnMetadata.INPUT_MODE, VoiceTurnMetadata.VOICE);
        return language == null ? request : request.withMetadata(VoiceTurnMetadata.LANGUAGE, language);
    }

    /** Stops the agent and the speaking; nothing more goes out for this turn. Runs in the conversation's scope. */
    void cancel() {
        cancelled = true;
        if (following != null) stopTurn();
        sentences.add(END);
    }

    /** Lets go of the turn, and cancels it while it is still this conversation's ({@link #stillOurs}). */
    private void stopTurn() {
        following.close();
        TurnId submitted = turnId;
        if (submitted != null && stillOurs(submitted)) context.registry().get(TurnService.class).cancel(submitted);
    }

    /**
     * Whether the turn is still this conversation's to stop: while it runs or stands in line, and while it
     * waits for the answer it asked for, which would otherwise hold every later turn of the session back.
     * Once someone answered it elsewhere — in the typed chat — it goes on as theirs; once it ended there is
     * nothing to stop.
     */
    private boolean stillOurs(TurnId submitted) {
        if (ended) return false;
        if (!asked) return true;
        return context.registry().get(TurnService.class).findTurn(submitted).map(Turn::waitsForAnswer).orElse(false);
    }

    /**
     * Tells the client that the turn waits for another turn of the session to end — a typed one still
     * running, or one that waits for an answer — rather than leaving it in silence until its turn comes.
     */
    private void tellIfQueued() {
        TurnId submitted = turnId;
        if (context.sessionTurns().unfinished(sessionId).filter(ahead -> !ahead.equals(submitted)).isPresent()) {
            output.send(new VoiceEvent.Queued(submitted.value()));
        }
    }

    private String transcribe() {
        var request = new LlmTranscriptionGatewayRequest(context.config().speechToTextConfig(), input.audio(),
                input.filename(), input.contentType(), language, null);
        String text = context.transcription().transcribe(request).text();
        if (!cancelled && text != null && !text.isBlank()) {
            output.send(new VoiceEvent.Transcript(text.strip()));
        }
        return text;
    }

    private void speakSentences() throws InterruptedException {
        if (!speak) {
            sentences.take();
            return;
        }
        for (String sentence = sentences.take(); !END.equals(sentence) && !cancelled; sentence = sentences.take()) {
            speakOne(sentence);
        }
    }

    /** Speaks one sentence; one that cannot be spoken is told as such, and the turn goes on. */
    private void speakOne(String sentence) {
        String text = SpokenTextFilter.spoken(sentence);
        if (text.isEmpty()) return;
        LlmSpeechResult speech;
        try {
            speech = context.speech().synthesize(new LlmSpeechGatewayRequest(
                    context.config().textToSpeechConfig(), text, voice, null));
        } catch (RuntimeException e) {
            log.warn("Could not speak a sentence in session {}: {}", sessionId, e.getMessage(), e);
            if (!cancelled) {
                output.send(new VoiceEvent.Error(Code.SPEECH_FAILED,
                        "Could not speak \"" + text + "\": " + e.getMessage()));
            }
            return;
        }
        if (cancelled) return;
        output.send(new VoiceEvent.Speech(++seq, text, speech.contentType()));
        output.sendAudio(speech.audio());
    }

    private void finish() {
        if (failure != null) {
            output.send(new VoiceEvent.Error(Code.TURN_FAILED, failure));
        } else if (asked) {
            List<InterruptionJson> open = context.sessionTurns().open(sessionId).stream()
                    .map(InterruptionJson::of).toList();
            output.send(new VoiceEvent.Incomplete(turnId.value(), open));
        } else if (done != null) {
            output.send(new VoiceEvent.Done(done.text(), done.verdict(), done.reason(), done.roundCap()));
        }
        output.send(new VoiceEvent.TurnDone());
    }

    /** The turn's frames as the conversation's events: the answer's tokens, its done frame, how it ended. */
    private final class Sink implements TurnFrameStream.Sink {

        @Override
        public void frame(TurnFrame frame) {
            if (cancelled) return;
            if ("token".equals(frame.type()) && frame.text() != null) {
                output.send(new VoiceEvent.Token(frame.text()));
                if (speak) sentences.addAll(splitter.add(frame.text()));
            } else if ("done".equals(frame.type())) {
                done = frame;
            } else if (PAUSES.contains(frame.type())) {
                speakPending();
            }
        }

        @Override
        public void asked(TurnId waiting) {
            asked = true;
        }

        @Override
        public void ended(String error) {
            failure = error;
            ended = !asked;
            speakPending();
            sentences.add(END);
        }

        /**
         * Puts what the splitter holds into the queue as a sentence of its own. The splitter is used on the
         * frames' thread alone; the speaking thread only reads the queue.
         */
        private void speakPending() {
            if (!speak) return;
            String pending = splitter.flush();
            if (!pending.isEmpty()) sentences.add(pending);
        }
    }
}
