package ai.mindconnect.agent.voice;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.ContentPart;
import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.session.domain.Steering;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.SessionTurnRequest;
import ai.mindconnect.agent.session.port.in.SessionHandle;
import ai.mindconnect.agent.session.port.in.Subscription;
import ai.mindconnect.agent.session.port.in.TurnHandle;
import ai.mindconnect.agent.voice.protocol.VoiceEvent;
import ai.mindconnect.agent.voice.protocol.VoiceEvent.Error.Code;
import ai.mindconnect.agent.api.rest.controller.TurnFrameStream;
import ai.mindconnect.agent.plugin.llm.AgentVoiceSetting;
import ai.mindconnect.agent.api.service.stream.TurnFrame;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * One exchange: what the caller said (audio or text) goes to the agent as a
 * turn of the session, the answer streams back as tokens, and each finished
 * sentence is spoken while the agent writes on. The turn is started on the
 * conversation's session handle and read like the REST chat endpoint's
 * ({@link TurnFrameStream}); it is steered and cancelled on the handle its
 * submit returned. Its frames arrive on
 * the runtime's threads, speaking happens on the turn's own, so a slow speech
 * call never holds up the agent; the speech of the next sentences is asked for
 * while one goes out ({@link Speaker}).
 */
final class VoiceTurn implements Runnable {

    private static final Logger log = LoggerFactory.getLogger(VoiceTurn.class);
    /**
     * Frames after which the answer's text pauses — for a tool, a sub-agent, or a question to the user —
     * so what it wrote so far is a finished utterance and is spoken now, not once the agent writes on.
     */
    private static final Set<String> PAUSES = Set.of("tool_call_started", "sub_agent_started",
            "interruption_requested");

    private final VoiceContext context;
    private final SessionHandle session;
    private final SessionId sessionId;
    private final String label;
    private final VoiceInput input;
    private final String language;
    private final boolean speak;
    private final VoiceTurnTally output;
    private final long startedAt = System.nanoTime();
    private final SentenceSplitter splitter = new SentenceSplitter();
    private final String voice;
    private final AgentVoiceSetting voiceSetting;
    private volatile Speaker speaker;
    private volatile Subscription following;
    /** The session's turn this one followed: the one it submitted, or the waiting one it answered. */
    private volatile TurnHandle submitted;
    private volatile boolean cancelled;
    private volatile TurnFrame done;
    private volatile boolean asked;
    private volatile boolean ended;
    private volatile String failure;
    /** Set by {@link #resume}: the frames' thread empties the splitter before the next text. */
    private volatile boolean dropPending;
    /** What the turn asked aloud and waits for an answer to by voice; {@code null} while it asks nothing. */
    private volatile Interruption asking;
    private volatile AnswerQuestionByVoice answering;
    /** How far the turn has got, for the log. */
    private volatile String stage = "starting";
    private volatile int answerCharacters;
    /** Set when {@link #run} is through: a cancel then cuts off nothing. */
    private volatile boolean over;

    /**
     * @param voiceSetting the configs the turn transcribes and speaks with (its greeting is not the turn's);
     *                     without a text-to-speech one the answer is not spoken
     * @param output       the turn's way out to the client, which names it in the log
     */
    VoiceTurn(VoiceContext context, SessionHandle session, VoiceInput input, String language, String voice,
              AgentVoiceSetting voiceSetting, VoiceTurnTally output) {
        this.context = context;
        this.session = session;
        this.sessionId = session.sessionId();
        this.label = output.label();
        this.input = input;
        this.language = language;
        this.speak = voiceSetting.textToSpeech() != null;
        this.output = output;
        this.voice = voice;
        this.voiceSetting = voiceSetting;
        this.speaker = new Speaker(context, sessionId, voice, voiceSetting.textToSpeech(), output);
    }

    @Override
    public void run() {
        log.info("Voice conversation in session {} turn {}: started by {}", sessionId, label, startedBy());
        try {
            speaker.speakIn(context.scope().get());
            if (input.answer() != null && goOn()) return;
            stage = input.text() != null ? "submitting" : "transcribing";
            String message = input.text() != null ? input.text() : transcribe();
            if (cancelled) return;
            if (message == null || message.isBlank()) {
                output.send(new VoiceEvent.Error("Nothing was heard in the recording", Code.NOTHING_HEARD));
                output.send(new VoiceEvent.TurnDone());
                ended = true;
                tellEnded("with nothing heard, no turn submitted");
                return;
            }
            stage = "submitting";
            SessionTurnRequest request = request(message);
            following = context.frameStream().stream(session.sessionId(),
                    listener -> submitted = session.submit(request, listener), new Sink());
            if (cancelled) {
                // Cancelled while the turn was being submitted: cancel() found nothing to stop yet.
                stopTurn();
                return;
            }
            tellSubmitted();
            tellIfQueued();
            speaker.send();
            if (cancelled) return;
            finish();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (RuntimeException e) {
            if (cancelled) return;
            log.warn("Voice conversation in session {} turn {} failed at stage {}: {}", sessionId, label, stage,
                    e.getMessage(), e);
            output.send(new VoiceEvent.Error(e.getMessage(), Code.FAILED));
            output.send(new VoiceEvent.TurnDone());
            tellEnded("failed: " + e.getClass().getSimpleName());
        } finally {
            over = true;
        }
    }

    String label() {
        return label;
    }

    /** The turn's way out, which also counts what the client reports about its speech. */
    VoiceTurnTally tally() {
        return output;
    }

    private String startedBy() {
        if (input.answer() != null) return "an answer of " + input.text().length() + " characters to the question"
                + " of session turn " + shortly(input.waitingTurn());
        if (input.text() != null) return "a text of " + input.text().length() + " characters";
        return "an utterance of " + input.audio().length + " bytes of " + input.contentType();
    }

    private void tellSubmitted() {
        stage = "submitted";
        log.info("Voice conversation in session {} turn {}: submitted as session turn {}", sessionId, label,
                shortly(turnId()));
    }

    private void tellEnded(String how) {
        log.info("Voice conversation in session {} turn {}: ended {} after {} ms: {} characters of answer, {}",
                sessionId, label, how, millisSoFar(), answerCharacters, output.summary());
    }

    private long millisSoFar() {
        return (System.nanoTime() - startedAt) / 1_000_000;
    }

    /** The first characters of a session turn's id: enough to find its other lines in the log. */
    static String shortly(TurnId turnId) {
        if (turnId == null) return "-";
        return turnId.value().length() <= 8 ? turnId.value() : turnId.value().substring(0, 8);
    }

    /**
     * Hears the waiting turn first, then hands it the answer, and speaks how it goes on. An answer that
     * reaches nothing — answered elsewhere meanwhile — lets go of the turn and returns {@code false}: what
     * was said is then a turn of its own.
     */
    private boolean goOn() throws InterruptedException {
        following = context.frameStream().stream(session.sessionId(),
                listener -> submitted = input.deliver(session, listener).orElse(null), new Sink());
        if (submitted == null) {
            following.close();
            following = null;
            log.info("Voice conversation in session {} turn {}: the answer reached no waiting question, it runs as"
                    + " a turn of its own", sessionId, label);
            return false;
        }
        tellSubmitted();
        output.send(new VoiceEvent.Answered());
        speaker.send();
        if (!cancelled) finish();
        return true;
    }

    /** What the turn asked aloud and waits for an answer to by voice; empty while it asks nothing. */
    Optional<Interruption> asking() {
        return Optional.ofNullable(asking);
    }

    /** The session's turn this one followed; {@code null} before it was submitted. */
    TurnId turnId() {
        TurnHandle turn = submitted;
        return turn == null ? null : turn.turnId();
    }

    /** How the agent takes an answer by voice, as it was when the turn asked. */
    AnswerQuestionByVoice answering() {
        return answering;
    }

    /** What was said, as the session's turn marked as one that came by voice ({@link VoiceTurnMetadata}). */
    private SessionTurnRequest request(String message) {
        SessionTurnRequest request = SessionTurnRequest.text(message)
                .withMetadata(VoiceTurnMetadata.INPUT_MODE, VoiceTurnMetadata.VOICE);
        return language == null ? request : request.withMetadata(VoiceTurnMetadata.LANGUAGE, language);
    }

    /**
     * Whether the turn still runs for this conversation: submitted, followed, and neither ended, nor
     * waiting for an answer, nor cancelled. What is said meanwhile goes into it ({@link #steer}).
     */
    boolean running() {
        return following != null && submitted != null && !cancelled && !asked && !ended;
    }

    /** Whether the turn has neither ended nor been cancelled: what ending the conversation now would stop. */
    boolean unfinished() {
        return !cancelled && !ended;
    }

    /**
     * Says {@code said} into the turn, as the typed chat steers a running turn; its answer to it is
     * spoken as it follows. {@link Steering#TURN_NOT_RUNNING} once the turn no longer runs.
     */
    Steering steer(String said) {
        TurnHandle running = submitted;
        if (!running()) return Steering.TURN_NOT_RUNNING;
        return running.steer(List.of(new ContentPart.Text(said)));
    }

    /**
     * Stops speaking what the answer has so far — the caller talks over it — while the turn goes on.
     * What the agent writes after it took up what was said meanwhile is spoken again ({@link #resume}).
     */
    void hush() {
        long dropped = speaker.hush();
        log.info("Voice conversation in session {} turn {}: hushed at stage {}, {} sentences not yet spoken dropped",
                sessionId, label, stage, dropped);
    }

    /**
     * Speaks again after {@link #hush}: what was said meanwhile was nothing, so the answer goes on from the
     * text that arrives now. What the hush dropped, and what the splitter held meanwhile, stays unspoken.
     */
    void resume() {
        log.info("Voice conversation in session {} turn {}: speaks again at stage {}", sessionId, label, stage);
        dropPending = true;
        speaker.resume();
    }

    /**
     * Stops the agent and the speaking; nothing more goes out for this turn.
     *
     * @param why what cancels it, for the log
     */
    void cancel(String why) {
        if (!cancelled && !over) {
            log.info("Voice conversation in session {} turn {}: cancelled ({}) at stage {} after {} ms: {}"
                            + " characters of answer, {}", sessionId, label, why, stage, millisSoFar(),
                    answerCharacters, output.summary());
        }
        cancelled = true;
        if (following != null) stopTurn();
        speaker.cancel();
    }

    /** Lets go of the turn, and cancels it while it is still this conversation's ({@link #stillOurs}). */
    private void stopTurn() {
        following.close();
        TurnHandle turn = submitted;
        if (turn != null && stillOurs(turn)) turn.cancel();
    }

    /**
     * Whether the turn is still this conversation's to stop: while it runs or stands in line, and while it
     * waits for the answer it asked for, which would otherwise hold every later turn of the session back.
     * Once someone answered it elsewhere — in the typed chat — it goes on as theirs; once it ended there is
     * nothing to stop.
     */
    private boolean stillOurs(TurnHandle turn) {
        if (ended) return false;
        if (!asked) return true;
        return session.findTurn(turn.turnId()).map(TurnHandle::getTurn).map(Turn::waitsForAnswer).orElse(false);
    }

    /**
     * Tells the client that the turn waits for another turn of the session to end — a typed one still
     * running, or one that waits for an answer — rather than leaving it in silence until its turn comes.
     */
    private void tellIfQueued() {
        TurnId ourTurn = submitted.turnId();
        if (session.findUnfinishedTurn().map(TurnHandle::turnId).filter(ahead -> !ahead.equals(ourTurn)).isPresent()) {
            output.send(new VoiceEvent.Queued(ourTurn.value()));
        }
    }

    private String transcribe() {
        String text = input.transcribed(context, sessionId, label, language, voiceSetting.speechToText());
        if (!cancelled && text != null && !text.isBlank()) {
            output.send(new VoiceEvent.Transcript(text.strip()));
        }
        return text;
    }

    private void finish() throws InterruptedException {
        String how;
        if (failure != null) {
            how = "with the failure of the session turn";
            output.send(new VoiceEvent.Error(failure, Code.FAILED));
        } else if (asked) {
            List<Interruption> open = session.getOpenInterruptions();
            boolean answerable = !open.isEmpty() && open.stream().allMatch(AnswerQuestionByVoice::answerable);
            AnswerQuestionByVoice setting = answerable ? AnswerQuestionByVoice.ofSession(context.registry(), sessionId) : AnswerQuestionByVoice.of();
            boolean byVoice = setting.enabled();
            how = "waiting for " + open.size() + " answers" + (byVoice ? ", asked aloud" : " in the chat");
            output.send(new VoiceEvent.Incomplete(submitted.turnId().value(), open, byVoice));
            if (byVoice) ask(open.getFirst(), setting);
        } else if (done != null) {
            how = "as " + done.status() + (done.incompleteReason() == null ? "" : " (" + done.incompleteReason() + ")");
            if (done.text() != null) answerCharacters = done.text().length();
            output.send(new VoiceEvent.Done(done.text(), done.status(), done.incompleteReason(), done.roundCap()));
        } else {
            how = "without a done frame";
        }
        output.send(new VoiceEvent.TurnDone());
        tellEnded(how);
    }

    /** Asks {@code question} aloud; the next utterance of the conversation is its answer. */
    private void ask(Interruption question, AnswerQuestionByVoice setting) throws InterruptedException {
        answering = setting;
        asking = question;
        say(setting.question(question));
    }

    /** Says {@code text} aloud, after everything the turn said; nothing without speech. */
    void say(String text) throws InterruptedException {
        if (!speak || cancelled) return;
        Speaker saying = new Speaker(context, sessionId, voice, voiceSetting.textToSpeech(), output);
        speaker = saying;
        saying.speakIn(context.scope().get());
        saying.add(text);
        saying.end();
        saying.send();
    }

    /** The turn's frames as the conversation's events: the answer's tokens, its done frame, how it ended. */
    private final class Sink implements TurnFrameStream.Sink {

        @Override
        public void frame(long sequence, TurnId turnId, TurnFrame frame) {
            if (cancelled) return;
            if ("token".equals(frame.type()) && frame.text() != null) {
                stage = "writing";
                answerCharacters += frame.text().length();
                output.send(new VoiceEvent.Token(frame.text()));
                if (dropPending) {
                    dropPending = false;
                    splitter.flush();
                }
                if (speak) splitter.add(frame.text()).forEach(speaker::add);
            } else if ("done".equals(frame.type())) {
                done = frame;
            } else if ("error".equals(frame.type())) {
                failure = frame.error();
            } else if (PAUSES.contains(frame.type())) {
                stage = frame.type();
                speakPending();
            } else if ("steered".equals(frame.type())) {
                output.send(new VoiceEvent.Steered(frame.messageId(), frame.text()));
                if (speaker.hushed()) {
                    // What it wrote before it took up what was said belongs to what the caller talked over.
                    splitter.flush();
                    speaker.resume();
                }
            }
        }

        @Override
        public void asked(TurnId waiting) {
            stage = "asking";
            asked = true;
        }

        @Override
        public void ended() {
            if (!asked) stage = "speaking what is left";
            ended = !asked;
            speakPending();
            speaker.end();
        }

        /**
         * Hands what the splitter holds to the speaker as a sentence of its own. The splitter is used on the
         * frames' thread alone.
         */
        private void speakPending() {
            if (!speak) return;
            String pending = splitter.flush();
            if (!pending.isEmpty()) speaker.add(pending);
        }
    }
}
