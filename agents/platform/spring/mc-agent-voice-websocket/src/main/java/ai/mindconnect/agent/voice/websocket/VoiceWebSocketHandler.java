package ai.mindconnect.agent.voice.websocket;

import ai.mindconnect.agent.api.rest.controller.WireJson;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessDeniedException;
import ai.mindconnect.agent.api.service.auth.RequestRefusedException;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.voice.VoiceContext;
import ai.mindconnect.agent.voice.VoiceConversation;
import ai.mindconnect.agent.voice.VoiceOutput;
import ai.mindconnect.agent.voice.protocol.VoiceCommand;
import ai.mindconnect.agent.voice.protocol.VoiceEvent;
import ai.mindconnect.agent.voice.protocol.VoiceEvent.Error.Code;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.socket.BinaryMessage;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketExtension;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.AbstractWebSocketHandler;
import org.springframework.web.socket.handler.ConcurrentWebSocketSessionDecorator;
import org.springframework.web.socket.handler.SessionLimitExceededException;

import java.io.IOException;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * The WebSocket side of a voice conversation: decodes the client's commands,
 * hands them and the audio frames to the connection's
 * {@link VoiceConversation}, and writes its events back. Sends go through a
 * {@link ConcurrentWebSocketSessionDecorator}, because a turn's tokens and
 * its speech come from different threads.
 *
 * <p>Messages are taken in pieces ({@link #supportsPartialMessages()}): the container keeps a buffer
 * of the size of the largest message it assembles, for as long as the connection lives, so a buffer
 * as large as an utterance would pin that much memory per connection. Audio pieces go straight to
 * the conversation, which holds an utterance to its limit; a command is put together here, to its own.
 */
public final class VoiceWebSocketHandler extends AbstractWebSocketHandler {

    private static final Logger log = LoggerFactory.getLogger(VoiceWebSocketHandler.class);
    private static final String SAID_BYE = "voice.saidBye";
    private static final int SEND_TIME_LIMIT_MS = 10_000;
    private static final int SEND_BUFFER_BYTES = 8 * 1024 * 1024;
    /** The container's buffer for one piece of a message, per connection. */
    private static final int PIECE_BYTES = 8 * 1024;
    /** The longest command: room for a first message or a typed text of some pages. */
    private static final int COMMAND_CHARS = 64 * 1024;

    private final VoiceContext context;
    private final ObjectMapper json;
    private final Map<String, Connection> connections = new ConcurrentHashMap<>();

    /**
     * @param json the host's mapper; the socket speaks it in the REST API's wire spelling ({@link WireJson}) and
     *             leaves out what an event does not carry, as the API's streams do
     */
    public VoiceWebSocketHandler(VoiceContext context, ObjectMapper json) {
        this.context = context;
        this.json = WireJson.of(json).copy().setDefaultPropertyInclusion(JsonInclude.Include.NON_NULL);
    }

    @Override
    public boolean supportsPartialMessages() {
        return true;
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession session) {
        // Per connection rather than on the container, so a host's mock-servlet tests still start.
        session.setBinaryMessageSizeLimit(PIECE_BYTES);
        session.setTextMessageSizeLimit(PIECE_BYTES);
        var out = new SessionOutput(
                new ConcurrentWebSocketSessionDecorator(session, SEND_TIME_LIMIT_MS, SEND_BUFFER_BYTES));
        UserId user = (UserId) session.getAttributes().get(VoiceHandshakeInterceptor.USER);
        Scope scope = (Scope) session.getAttributes().get(VoiceHandshakeInterceptor.SCOPE);
        connections.put(session.getId(), new Connection(new VoiceConversation(context, scope, user, out), out));
        log.info("Voice connection {} of {}: extensions {}, browser {}", session.getId(), user,
                session.getExtensions().stream().map(WebSocketExtension::getName).toList(),
                session.getHandshakeHeaders().getFirst("User-Agent"));
    }

    @Override
    public void handleTransportError(WebSocketSession session, Throwable error) {
        log.warn("Voice connection {} failed in transport: {}", session.getId(), error.toString());
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) throws IOException {
        Connection connection = connections.get(session.getId());
        if (!connection.collect(message.getPayload(), message.isLast())) return;
        String command = connection.takeCommand();
        if (command == null) {
            connection.output.send(new VoiceEvent.Error(Code.MESSAGE_TOO_LONG,
                    "A message may carry at most " + COMMAND_CHARS + " characters"));
            return;
        }
        VoiceOutput reply = connection.output;
        try {
            handle(session, connection.conversation, json.readValue(command, VoiceCommand.class));
        } catch (JsonProcessingException e) {
            refuse(session, reply, Code.BAD_MESSAGE, "Unreadable message: " + e.getOriginalMessage());
        } catch (IllegalArgumentException e) {
            refuse(session, reply, Code.BAD_REQUEST, e.getMessage());
        } catch (AccessDeniedException e) {
            refuse(session, reply, Code.FORBIDDEN, e.getMessage());
        } catch (RequestRefusedException e) {
            // The REST API's refusal of a session: what the caller may not see is not found, as there.
            refuse(session, reply, e.reason() == RequestRefusedException.Reason.NOT_FOUND ? Code.NOT_FOUND
                    : Code.FORBIDDEN, e.getMessage());
        }
    }

    private static void refuse(WebSocketSession session, VoiceOutput reply, Code code, String message) {
        log.warn("Voice connection {}: a command was refused with {}", session.getId(), code);
        reply.send(new VoiceEvent.Error(code, message));
    }

    private static void handle(WebSocketSession session, VoiceConversation conversation, VoiceCommand command)
            throws IOException {
        switch (command) {
            case VoiceCommand.Start start -> conversation.start(start);
            case VoiceCommand.AudioEnd ignored -> conversation.endOfUtterance();
            case VoiceCommand.Text text -> conversation.text(text.text());
            case VoiceCommand.Hush ignored -> conversation.hush();
            case VoiceCommand.Resume ignored -> conversation.resume();
            case VoiceCommand.Cancel ignored -> conversation.cancel();
            case VoiceCommand.ClientEvent event ->
                    conversation.clientEvent(event.event(), event.sequence(), event.reason());
            case VoiceCommand.Bye bye -> {
                log.info("Voice connection {}: client sent bye ({})", session.getId(), bye.why());
                session.getAttributes().put(SAID_BYE, bye.why() == null ? "" : bye.why());
                session.close(CloseStatus.NORMAL);
            }
        }
    }

    @Override
    protected void handleBinaryMessage(WebSocketSession session, BinaryMessage message) {
        var payload = message.getPayload();
        byte[] chunk = new byte[payload.remaining()];
        payload.get(chunk);
        connections.get(session.getId()).conversation.audio(chunk);
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        Connection connection = connections.remove(session.getId());
        if (connection == null) return;
        connection.output.tellDropped();
        connection.conversation.close("code " + status.getCode()
                + (status.getReason() == null || status.getReason().isBlank() ? "" : " " + status.getReason())
                + (session.getAttributes().containsKey(SAID_BYE)
                        ? ", the client said bye: " + session.getAttributes().get(SAID_BYE) : ", without a bye"));
    }

    /**
     * One client's conversation, the command whose pieces are still arriving, and the one way frames go
     * out: an error answered here must queue behind a turn's frames, never be written beside them.
     */
    private static final class Connection {

        private final VoiceConversation conversation;
        private final SessionOutput output;
        private final StringBuilder command = new StringBuilder();
        private boolean tooLong;

        Connection(VoiceConversation conversation, SessionOutput output) {
            this.conversation = conversation;
            this.output = output;
        }

        /** Adds a piece of a command; whether it was the last. A command that grows too long is dropped. */
        boolean collect(String piece, boolean last) {
            if (!tooLong && command.length() + piece.length() <= COMMAND_CHARS) {
                command.append(piece);
            } else {
                tooLong = true;
                command.setLength(0);
            }
            return last;
        }

        /** The whole command, or {@code null} for one that was too long; ready for the next. */
        String takeCommand() {
            String whole = tooLong ? null : command.toString();
            command.setLength(0);
            tooLong = false;
            return whole;
        }
    }

    /**
     * The conversation's events as frames on the decorated session. A frame that cannot go out is told in
     * the log: the first one dropped on a closed socket, and how many followed it when the connection ends.
     */
    private final class SessionOutput implements VoiceOutput {

        private final WebSocketSession session;
        private volatile String sessionId;
        private final AtomicInteger droppedOnClosedSocket = new AtomicInteger();

        SessionOutput(WebSocketSession session) {
            this.session = session;
        }

        @Override
        public void send(VoiceEvent event) {
            if (event instanceof VoiceEvent.Ready ready) sessionId = ready.sessionId();
            try {
                if (open(event.type())) session.sendMessage(new TextMessage(json.writeValueAsString(event)));
            } catch (IOException | SessionLimitExceededException e) {
                tellNotSent(event.type(), e);
            }
        }

        @Override
        public void sendAudio(byte[] audio) {
            try {
                if (open("audio")) session.sendMessage(new BinaryMessage(audio));
            } catch (IOException | SessionLimitExceededException e) {
                tellNotSent("audio", e);
            }
        }

        private boolean open(String frameType) {
            if (session.isOpen()) return true;
            if (droppedOnClosedSocket.getAndIncrement() == 0) {
                log.warn("Voice connection {} (session {}): {} frame dropped, the socket is closed; later frames are"
                        + " counted", session.getId(), sessionId, frameType);
            }
            return false;
        }

        private void tellNotSent(String frameType, Exception e) {
            log.warn("Voice connection {} (session {}): could not send {} frame: {}", session.getId(), sessionId,
                    frameType, e.toString());
        }

        void tellDropped() {
            int dropped = droppedOnClosedSocket.get();
            if (dropped > 1) {
                log.warn("Voice connection {} (session {}): {} frames dropped in all because the socket was closed",
                        session.getId(), sessionId, dropped);
            }
        }
    }
}
