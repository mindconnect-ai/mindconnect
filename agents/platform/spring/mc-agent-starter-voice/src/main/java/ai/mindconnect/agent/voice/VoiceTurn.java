package ai.mindconnect.agent.voice;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.ContentPart;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.session.port.in.Subscription;
import ai.mindconnect.agent.voice.protocol.VoiceEvent;
import ai.mindconnect.agentrest.service.TurnFrameStream;
import ai.mindconnect.agentrest.stream.TurnFrame;
import ai.mindconnect.llm.gateway.domain.LlmSpeechGatewayRequest;
import ai.mindconnect.llm.gateway.domain.LlmTranscriptionGatewayRequest;
import ai.mindconnect.llm.model.domain.LlmSpeechResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;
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

    private final VoicePorts ports;
    private final SessionId sessionId;
    private final Input input;
    private final String language;
    private final String voice;
    private final boolean speak;
    private final VoiceOutput output;
    private final SentenceSplitter splitter = new SentenceSplitter();
    private final BlockingQueue<String> sentences = new LinkedBlockingQueue<>();
    private volatile Subscription following;
    private volatile boolean cancelled;
    private volatile String reply;
    private volatile boolean asked;
    private volatile boolean finished;
    private volatile String failure;
    private int seq;

    VoiceTurn(VoicePorts ports, SessionId sessionId, Input input, String language, String voice, boolean speak,
              VoiceOutput output) {
        this.ports = ports;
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
                output.send(new VoiceEvent.Error("nothing-heard", "Nothing was heard in the recording"));
                output.send(new VoiceEvent.TurnDone());
                return;
            }
            following = ports.frameStream().stream(listener -> ports.sessionTurns().submit(sessionId,
                    List.of(new ContentPart.Text(message)), listener), new Sink());
            if (cancelled) {
                // Cancelled while the turn was being submitted: cancel() found nothing to stop yet.
                stopTurn();
                return;
            }
            speakSentences();
            if (cancelled) return;
            finish();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (RuntimeException e) {
            if (cancelled) return;
            log.warn("Voice turn in session {} failed: {}", sessionId, e.getMessage(), e);
            output.send(new VoiceEvent.Error("turn-failed", e.getMessage()));
            output.send(new VoiceEvent.TurnDone());
        }
    }

    /** Stops the agent and the speaking; nothing more goes out for this turn. Runs in the conversation's scope. */
    void cancel() {
        cancelled = true;
        if (following != null) stopTurn();
        sentences.add(END);
    }

    /**
     * Lets go of the turn and cancels it unless it has ended: a running one, and one that waits for an
     * answer, which would otherwise hold every later turn of the session back.
     */
    private void stopTurn() {
        following.close();
        if (!finished) ports.sessionTurns().cancel(sessionId);
    }

    private String transcribe() {
        var request = new LlmTranscriptionGatewayRequest(ports.settings().speechToTextConfig(), input.audio(),
                input.filename(), input.contentType(), language, null);
        String text = ports.transcription().transcribe(request).text();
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
        if (!cancelled) speakOne(splitter.flush());
    }

    private void speakOne(String sentence) {
        String text = SpokenTextFilter.spoken(sentence);
        if (text.isEmpty()) return;
        LlmSpeechResult speech = ports.speech().synthesize(new LlmSpeechGatewayRequest(
                ports.settings().textToSpeechConfig(), text, voice, null));
        if (cancelled) return;
        output.send(new VoiceEvent.Speech(++seq, text, speech.contentType()));
        output.sendAudio(speech.audio());
    }

    private void finish() {
        if (failure != null) {
            output.send(new VoiceEvent.Error("turn-failed", failure));
        } else if (asked) {
            output.send(new VoiceEvent.Error("approval-required",
                    "The agent waits for an answer (a tool approval or a question), which a voice conversation cannot give"));
        } else {
            output.send(new VoiceEvent.Reply(reply));
        }
        output.send(new VoiceEvent.TurnDone());
    }

    /** The turn's frames as the conversation's events: the answer's tokens, its whole text, how it ended. */
    private final class Sink implements TurnFrameStream.Sink {

        @Override
        public void frame(TurnFrame frame) {
            if (cancelled) return;
            if ("token".equals(frame.type()) && frame.text() != null) {
                output.send(new VoiceEvent.Token(frame.text()));
                if (speak) sentences.addAll(splitter.add(frame.text()));
            } else if ("done".equals(frame.type())) {
                reply = frame.text();
            }
        }

        @Override
        public void asked(TurnId turnId) {
            asked = true;
        }

        @Override
        public void ended(String error) {
            failure = error;
            finished = !asked;
            sentences.add(END);
        }
    }
}
