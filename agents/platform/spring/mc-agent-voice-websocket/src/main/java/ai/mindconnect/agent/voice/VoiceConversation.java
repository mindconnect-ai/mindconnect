package ai.mindconnect.agent.voice;

import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.loop.domain.ContentPart;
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
    private VoiceCommand.Start start;
    private SessionId sessionId;
    private boolean speak;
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
            speak = context.llmConfigRepository().findResolvedByName(context.config().textToSpeechConfig()).isPresent();
        });
        log.info("Voice conversation open: session {} for {} (speech {})", sessionId, user, speak ? "on" : "off");
        output.send(new VoiceEvent.Ready(sessionId.value(), speak));
        if (command.message() != null && !command.message().isBlank()) {
            run(VoiceTurn.Input.ofText(command.message()));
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
        run(VoiceTurn.Input.ofAudio(audio, start == null ? null : start.inputFormat()));
    }

    public synchronized void text(String text) {
        if (text == null || text.isBlank()) return;
        run(VoiceTurn.Input.ofText(text));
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
        cancelTurn();
        utterance.reset();
        droppingUtterance = false;
    }

    public void close() {
        cancel();
    }

    /**
     * Says the input into the conversation's turn while it runs; otherwise starts a turn for it. Steering
     * needs the words first, so the recording is transcribed on a thread of its own.
     */
    private void run(VoiceTurn.Input input) {
        if (sessionId == null) {
            output.send(new VoiceEvent.Error(Code.NOT_STARTED, "Send a start message first"));
            return;
        }
        VoiceTurn running = turn;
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
    private void steer(VoiceTurn running, VoiceTurn.Input input) {
        String text;
        try {
            text = VoiceTurn.transcribed(context, input, language());
        } catch (RuntimeException e) {
            log.warn("Voice conversation in session {}: could not transcribe: {}", sessionId, e.getMessage(), e);
            output.send(new VoiceEvent.Error(Code.NOTHING_HEARD, "Could not transcribe: " + e.getMessage()));
            running.resume();
            return;
        }
        if (text == null || text.isBlank()) {
            output.send(new VoiceEvent.Error(Code.NOTHING_HEARD, "Nothing was heard in the recording"));
            running.resume();
            return;
        }
        if (input.text() == null) output.send(new VoiceEvent.Transcript(text.strip()));
        if (running.steer(List.of(new ContentPart.Text(text.strip()))) == Steering.ACCEPTED) {
            output.send(new VoiceEvent.Steered());
            return;
        }
        synchronized (this) {
            if (turn == running) startTurn(VoiceTurn.Input.ofText(text.strip()));
        }
    }

    private String language() {
        return start.language() != null ? start.language() : context.config().language();
    }

    /** Starts a turn on its own thread; a turn of this conversation that has not ended is cancelled first. */
    private void startTurn(VoiceTurn.Input input) {
        cancelTurn();
        VoiceTurn next = new VoiceTurn(context, sessionId, input, language(), start.voice(), speak, output);
        turn = next;
        Thread.ofVirtual().name("voice-turn-" + sessionId.value()).start(() -> context.scope().runIn(scope, next));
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
        return context.chatOpening().open(AgentId.of(command.agentId()), user, null, null, List.of()).id();
    }
}
