package ai.mindconnect.agent.voice;

import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.api.service.AgentSpeechConfig;
import ai.mindconnect.agent.loop.domain.ContentPart;
import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.session.domain.Steering;
import ai.mindconnect.agent.voice.protocol.VoiceCommand;
import ai.mindconnect.agent.voice.protocol.VoiceEvent;
import ai.mindconnect.agent.voice.protocol.VoiceEvent.Error.Code;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.ByteArrayOutputStream;
import java.util.List;

/**
 * One connection's conversation with one agent session: collects the audio of
 * an utterance and runs a {@link VoiceTurn} for it — or, while the
 * conversation's turn still runs, says it into that turn, as the typed chat
 * steers. Talking over the agent hushes its voice, not its turn; only an
 * explicit cancel or the end of the conversation stops the turn. The scope and user were taken from the
 * handshake; every piece of work runs inside that scope again, because the
 * connection's messages arrive on threads that never saw the request.
 */
public final class VoiceConversation {

    private static final Logger log = LoggerFactory.getLogger(VoiceConversation.class);

    private final VoiceContext context;
    private final Scope scope;
    private final UserId user;
    private final VoiceOutput output;
    private final ByteArrayOutputStream utterance = new ByteArrayOutputStream();
    private final long openedAt = System.nanoTime();
    private VoiceCommand.Start start;
    private SessionId sessionId;
    /** The configs of the session's agent, found again for every turn ({@link VoiceContext#speechConfig}). */
    private volatile AgentSpeechConfig speech;
    private volatile boolean speak;
    private VoiceTurn turn;
    /** The recording outgrew one utterance: the rest of it is dropped until it ends or is cancelled. */
    private boolean droppingUtterance;

    /** @param scope the handshake's scope: its namespace, on behalf of its user */
    public VoiceConversation(VoiceContext context, Scope scope, UserId user, VoiceOutput output) {
        this.context = context;
        this.scope = scope;
        this.user = user;
        this.output = output;
    }

    /**
     * Opens the conversation. Refused as the REST API refuses it: a session the caller may not see as
     * not found, one they may see but not write in as forbidden — thrown, for the connection to tell.
     */
    public synchronized void start(VoiceCommand.Start command) {
        if (sessionId != null) {
            output.send(new VoiceEvent.Error(Code.ALREADY_STARTED, "The conversation is already open"));
            return;
        }
        context.scope().runIn(scope, () -> {
            SessionId opened = openSession(command);
            start = command;
            sessionId = opened;
            findSpeechConfig();
        });
        log.info("Voice conversation open: session {} for {} (speech {}, speech-to-text '{}', text-to-speech '{}')",
                sessionId, user, speak ? "on" : "off", speech.speechToText(), speech.textToSpeech());
        output.send(new VoiceEvent.Ready(sessionId.value(), speak));
        if (command.message() != null && !command.message().isBlank()) {
            run(VoiceInput.ofText(command.message()));
        }
    }

    public synchronized void audio(byte[] chunk) {
        if (droppingUtterance) return;
        if (utterance.size() + chunk.length > context.config().maxUtteranceBytes()) {
            utterance.reset();
            droppingUtterance = true;
            output.send(new VoiceEvent.Error(Code.UTTERANCE_TOO_LONG, "The recording is too long for one turn"));
            return;
        }
        utterance.writeBytes(chunk);
    }

    public synchronized void endOfUtterance() {
        if (droppingUtterance) {
            droppingUtterance = false;
            return;
        }
        byte[] audio = utterance.toByteArray();
        utterance.reset();
        if (audio.length == 0) {
            output.send(new VoiceEvent.Error(Code.NOTHING_HEARD, "No audio arrived for this turn"));
            return;
        }
        run(VoiceInput.ofAudio(audio, start == null ? null : start.inputFormat()));
    }

    public synchronized void text(String text) {
        if (text == null || text.isBlank()) return;
        run(VoiceInput.ofText(text));
    }

    /** Stops speaking the running turn's answer so far; the turn goes on ({@link VoiceTurn#hush}). */
    public synchronized void hush() {
        if (turn != null) turn.hush();
    }

    /** Speaks the running turn's answer again from what comes next, after a hush that came to nothing. */
    public synchronized void resume() {
        if (turn != null) turn.resume();
    }

    /** Cancels the conversation's turn — no other turn of the session — and drops the audio of this utterance. */
    public synchronized void cancel() {
        log.info("Voice conversation in session {}: cancel asked", sessionId);
        stop();
    }

    /** Ends the conversation with its connection; {@code why} says how the connection ended, for the log. */
    public synchronized void close(String why) {
        VoiceTurn running = turn;
        log.info("Voice conversation closed: session {} for {} after {} s ({}){}", sessionId, user,
                (System.nanoTime() - openedAt) / 1_000_000_000L, why,
                running != null && running.unfinished() ? ", its running turn is cancelled" : "");
        stop();
    }

    private void stop() {
        cancelTurn();
        utterance.reset();
        droppingUtterance = false;
    }

    /**
     * Says the input into the conversation's turn while it runs; otherwise starts a turn for it. Steering
     * needs the words first, so the recording is transcribed on a thread of its own. Each input asks again
     * whether the caller may still write in the session, as {@link #start} did, so that one who lost it
     * since neither starts a turn, nor steers one, nor answers its question; refused as there, thrown.
     */
    private void run(VoiceInput input) {
        if (sessionId == null) {
            output.send(new VoiceEvent.Error(Code.NOT_STARTED, "Send a start message first"));
            return;
        }
        context.scope().runIn(scope, () -> context.sessionAccess().require(sessionId, user, AccessAction.WRITE));
        VoiceTurn running = turn;
        if (running != null && running.asking().isPresent()) {
            Thread.ofVirtual().name("voice-answer-" + sessionId.value())
                    .start(() -> context.scope().runIn(scope, () -> answer(running, input)));
            return;
        }
        if (running != null && running.running()) {
            Thread.ofVirtual().name("voice-steer-" + sessionId.value())
                    .start(() -> context.scope().runIn(scope, () -> steer(running, input)));
            return;
        }
        startTurn(input);
    }

    /**
     * Says what was heard into {@code running}; one that ended meanwhile gets a turn of its own after it.
     * Nothing heard changes nothing: the turn goes on, and so does its voice.
     */
    private void steer(VoiceTurn running, VoiceInput input) {
        String text = heard(input);
        if (text == null) {
            running.resume();
            return;
        }
        if (running.steer(List.of(new ContentPart.Text(text))) == Steering.ACCEPTED) {
            output.send(new VoiceEvent.Steered());
            return;
        }
        synchronized (this) {
            if (turn == running) startTurn(VoiceInput.ofText(text));
        }
    }

    /**
     * Takes what was heard as the answer to what {@code waiting} asked aloud ({@link AnswerQuestionByVoice}).
     * Nothing heard changes nothing: the question stays open. An answer to an approval that is neither yes
     * nor no is said to be not understood, and the question stays open; one asked while the question was
     * answered elsewhere is a turn of its own.
     */
    private void answer(VoiceTurn waiting, VoiceInput input) {
        String text = heard(input);
        if (text == null) return;
        Interruption question = waiting.asking().orElseThrow();
        InterruptionAnswer answer = waiting.answering().answer(question, text);
        if (answer == null && stillOpen(question)) {
            try {
                waiting.say(waiting.answering().notUnderstood());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return;
        }
        synchronized (this) {
            if (turn != waiting) {
                run(VoiceInput.ofText(text));
            } else if (answer == null) {
                startTurn(VoiceInput.ofText(text));
            } else {
                // The waiting turn goes on with the answer: it is not cancelled, the new one follows it.
                turn = null;
                startTurn(VoiceInput.ofAnswer(text, waiting.turnId(), answer));
            }
        }
    }

    private boolean stillOpen(Interruption question) {
        return context.sessionTurnService().getOpenInterruptions(sessionId).stream().anyMatch(open -> open.id().equals(question.id()));
    }

    /**
     * What {@code input} says, stripped, told as the transcript where it was spoken; {@code null}, told as
     * nothing heard, where it says nothing or could not be transcribed.
     */
    private String heard(VoiceInput input) {
        String text;
        try {
            text = input.transcribed(context, sessionId, language(), speech.speechToText());
        } catch (RuntimeException e) {
            log.warn("Voice conversation in session {}: could not transcribe: {}", sessionId, e.getMessage(), e);
            output.send(new VoiceEvent.Error(Code.NOTHING_HEARD, "Could not transcribe: " + e.getMessage()));
            return null;
        }
        if (text == null || text.isBlank()) {
            output.send(new VoiceEvent.Error(Code.NOTHING_HEARD, "Nothing was heard in the recording"));
            return null;
        }
        if (input.text() == null) output.send(new VoiceEvent.Transcript(text.strip()));
        return text.strip();
    }

    private String language() {
        return start.language() != null ? start.language() : context.config().language();
    }

    /** Starts a turn on its own thread; a turn of this conversation that has not ended is cancelled first. */
    private void startTurn(VoiceInput input) {
        if (turn != null && turn.unfinished()) {
            log.info("Voice conversation in session {}: a new turn replaces the one still running", sessionId);
        }
        cancelTurn();
        context.scope().runIn(scope, this::findSpeechConfig);
        VoiceTurn next = new VoiceTurn(context, sessionId, input, language(), start.voice(),
                speak ? speech : new AgentSpeechConfig(speech.speechToText(), null), output);
        turn = next;
        Thread.ofVirtual().name("voice-turn-" + sessionId.value()).start(() -> context.scope().runIn(scope, next));
    }

    /**
     * The configs of the session's agent as it is now, and whether answers are spoken: only where the
     * config to speak with exists. In the conversation's scope.
     */
    private void findSpeechConfig() {
        speech = context.speechConfig(sessionId);
        speak = context.llmConfigRepository().findResolvedByName(speech.textToSpeech()).isPresent();
    }

    private void cancelTurn() {
        VoiceTurn running = turn;
        if (running != null) context.scope().runIn(scope, running::cancel);
        turn = null;
    }

    /**
     * The session to talk in: one of the caller's to continue, checked as the REST API checks it before a
     * chat message, or a new one on the agent, opened for the caller as {@code POST /api/sessions} opens one.
     */
    private SessionId openSession(VoiceCommand.Start command) {
        if (command.sessionId() != null && !command.sessionId().isBlank()) {
            return context.sessionAccess().require(SessionId.of(command.sessionId()), user, AccessAction.WRITE).id();
        }
        if (command.agentId() == null || command.agentId().isBlank()) {
            throw new IllegalArgumentException("Name an agentId or a sessionId to continue");
        }
        return context.sessionStarter().startSession(AgentId.of(command.agentId()), user, null, null, List.of()).id();
    }
}
