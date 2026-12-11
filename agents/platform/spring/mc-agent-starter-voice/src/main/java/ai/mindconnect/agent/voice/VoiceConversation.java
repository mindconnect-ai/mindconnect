package ai.mindconnect.agent.voice;

import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.voice.protocol.VoiceCommand;
import ai.mindconnect.agent.voice.protocol.VoiceEvent;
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

    private final VoicePorts ports;
    private final Scope scope;
    private final UserId user;
    private final VoiceOutput output;
    private final ByteArrayOutputStream utterance = new ByteArrayOutputStream();
    private VoiceCommand.Start start;
    private SessionId sessionId;
    private boolean speak;
    private VoiceTurn turn;

    /** @param scope the handshake's scope: its namespace, on behalf of its user */
    public VoiceConversation(VoicePorts ports, Scope scope, UserId user, VoiceOutput output) {
        this.ports = ports;
        this.scope = scope;
        this.user = user;
        this.output = output;
    }

    public synchronized void start(VoiceCommand.Start command) {
        if (sessionId != null) {
            output.send(new VoiceEvent.Error("already-started", "The conversation is already open"));
            return;
        }
        ports.scope().runIn(scope, () -> {
            SessionId opened = openSession(command);
            start = command;
            sessionId = opened;
            speak = ports.llmConfigRepository().findResolvedByName(ports.settings().textToSpeechConfig()).isPresent();
        });
        log.info("Voice conversation open: session {} for {} (speech {})", sessionId, user, speak ? "on" : "off");
        output.send(new VoiceEvent.Ready(sessionId.value(), speak));
        if (command.message() != null && !command.message().isBlank()) {
            run(VoiceTurn.Input.ofText(command.message()));
        }
    }

    public synchronized void audio(byte[] chunk) {
        if (utterance.size() + chunk.length > ports.settings().maxUtteranceBytes()) {
            utterance.reset();
            output.send(new VoiceEvent.Error("utterance-too-long", "The recording is too long for one turn"));
            return;
        }
        utterance.writeBytes(chunk);
    }

    public synchronized void endOfUtterance() {
        byte[] audio = utterance.toByteArray();
        utterance.reset();
        if (audio.length == 0) {
            output.send(new VoiceEvent.Error("nothing-heard", "No audio arrived for this turn"));
            return;
        }
        run(VoiceTurn.Input.ofAudio(audio, start == null ? null : start.inputFormat()));
    }

    public synchronized void text(String text) {
        if (text == null || text.isBlank()) return;
        run(VoiceTurn.Input.ofText(text));
    }

    public synchronized void cancel() {
        VoiceTurn running = turn;
        if (running != null) ports.scope().runIn(scope, running::cancel);
        turn = null;
        utterance.reset();
    }

    public void close() {
        cancel();
    }

    /** Starts a turn on its own thread; a turn still running is interrupted by the new one. */
    private void run(VoiceTurn.Input input) {
        if (sessionId == null) {
            output.send(new VoiceEvent.Error("not-started", "Send a start message first"));
            return;
        }
        cancel();
        String language = start.language() != null ? start.language() : ports.settings().language();
        VoiceTurn next = new VoiceTurn(ports, sessionId, input, language, start.voice(), speak, output);
        turn = next;
        Thread.ofVirtual().name("voice-turn-" + sessionId.value()).start(() -> ports.scope().runIn(scope, next));
    }

    /**
     * The session to talk in: one of the caller's to continue, as the REST API checks it before a chat
     * message, or a new one on the named agent, opened for the caller as the REST API opens one.
     */
    private SessionId openSession(VoiceCommand.Start command) {
        if (command.sessionId() != null && !command.sessionId().isBlank()) {
            return ports.sessionAccess().owned(SessionId.of(command.sessionId()), user)
                    .map(ManagedSession::id)
                    .orElseThrow(() -> new IllegalArgumentException("No such session: " + command.sessionId()));
        }
        if (command.agent() == null || command.agent().isBlank()) {
            throw new IllegalArgumentException("Name an agent or a session to continue");
        }
        AgentManagement agentManagement = ports.registry().get(AgentManagement.class);
        ManagedAgent agent = agentManagement.findAgentByName(command.agent())
                .or(() -> agentManagement.findAgentById(AgentId.of(command.agent())))
                .orElseThrow(() -> new IllegalArgumentException("No such agent: " + command.agent()));
        return ports.chatOpening().open(agent.id(), user, null, null, List.of()).id();
    }
}
