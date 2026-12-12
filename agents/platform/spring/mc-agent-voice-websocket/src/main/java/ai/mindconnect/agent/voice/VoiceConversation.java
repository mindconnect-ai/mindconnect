package ai.mindconnect.agent.voice;

import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.voice.protocol.VoiceCommand;
import ai.mindconnect.agent.voice.protocol.VoiceEvent;
import ai.mindconnect.agent.voice.protocol.VoiceEvent.Error.Code;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.ByteArrayOutputStream;
import java.util.List;

/**
 * One connection's conversation with one agent session: collects the audio of
 * an utterance, runs a {@link VoiceTurn} for it, and cancels the running turn
 * when the caller interrupts. The scope and user were taken from the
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

    /** Cancels the conversation's turn — no other turn of the session — and drops the audio of this utterance. */
    public synchronized void cancel() {
        cancelTurn();
        utterance.reset();
        droppingUtterance = false;
    }

    public void close() {
        cancel();
    }

    /** Starts a turn on its own thread; a turn still running is interrupted by the new one. */
    private void run(VoiceTurn.Input input) {
        if (sessionId == null) {
            output.send(new VoiceEvent.Error(Code.NOT_STARTED, "Send a start message first"));
            return;
        }
        cancelTurn();
        String language = start.language() != null ? start.language() : context.config().language();
        VoiceTurn next = new VoiceTurn(context, sessionId, input, language, start.voice(), speak, output);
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
        return context.sessionStarter().startSession(AgentId.of(command.agentId()), user, null, null, List.of()).id();
    }
}
