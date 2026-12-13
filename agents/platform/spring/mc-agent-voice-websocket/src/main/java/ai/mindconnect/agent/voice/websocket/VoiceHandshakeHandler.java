package ai.mindconnect.agent.voice.websocket;

import org.springframework.http.server.ServerHttpRequest;
import org.springframework.web.socket.WebSocketExtension;
import org.springframework.web.socket.server.support.DefaultHandshakeHandler;

import java.util.List;

/**
 * The handshake of a voice connection: it agrees to no extension, so frames are not compressed
 * ({@code permessage-deflate}). The audio is compressed already, and browsers on an iPhone close the
 * connection with a protocol error (1002) when the server's compressed speech frames arrive.
 */
public final class VoiceHandshakeHandler extends DefaultHandshakeHandler {

    @Override
    protected List<WebSocketExtension> filterRequestedExtensions(ServerHttpRequest request,
            List<WebSocketExtension> requestedExtensions, List<WebSocketExtension> supportedExtensions) {
        return List.of();
    }
}
