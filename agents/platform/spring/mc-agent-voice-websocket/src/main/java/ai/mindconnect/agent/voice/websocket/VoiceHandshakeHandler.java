package ai.mindconnect.agent.voice.websocket;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.http.server.ServletServerHttpRequest;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.server.HandshakeFailureException;
import org.springframework.web.socket.server.HandshakeHandler;
import org.springframework.web.socket.server.support.DefaultHandshakeHandler;

import java.util.Collections;
import java.util.Enumeration;
import java.util.Map;

/**
 * The handshake of a voice connection: it agrees to no extension, so frames are not compressed
 * ({@code permessage-deflate}). The audio is compressed already, and browsers on an iPhone close the
 * connection with a protocol error (1002) when the server's compressed speech frames arrive. The
 * container agrees to extensions by itself from the request's header, so the header is kept from it.
 */
public final class VoiceHandshakeHandler implements HandshakeHandler {

    static final String EXTENSIONS_HEADER = "Sec-WebSocket-Extensions";

    private final HandshakeHandler handshakeHandler = new DefaultHandshakeHandler();

    @Override
    public boolean doHandshake(ServerHttpRequest request, ServerHttpResponse response,
            WebSocketHandler handler, Map<String, Object> attributes) throws HandshakeFailureException {
        ServerHttpRequest asked = request instanceof ServletServerHttpRequest servlet
                ? new ServletServerHttpRequest(withoutExtensions(servlet.getServletRequest())) : request;
        return handshakeHandler.doHandshake(asked, response, handler, attributes);
    }

    static HttpServletRequest withoutExtensions(HttpServletRequest request) {
        return new HttpServletRequestWrapper(request) {
            @Override
            public String getHeader(String name) {
                return EXTENSIONS_HEADER.equalsIgnoreCase(name) ? null : super.getHeader(name);
            }

            @Override
            public Enumeration<String> getHeaders(String name) {
                return EXTENSIONS_HEADER.equalsIgnoreCase(name) ? Collections.emptyEnumeration() : super.getHeaders(name);
            }

            @Override
            public Enumeration<String> getHeaderNames() {
                return Collections.enumeration(Collections.list(super.getHeaderNames()).stream()
                        .filter(name -> !EXTENSIONS_HEADER.equalsIgnoreCase(name)).toList());
            }
        };
    }
}
