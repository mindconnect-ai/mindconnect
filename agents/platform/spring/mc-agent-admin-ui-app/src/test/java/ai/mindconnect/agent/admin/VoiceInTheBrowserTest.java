package ai.mindconnect.agent.admin;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.scope.ThreadBoundScopeSupplier;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.scope.Namespace;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Locale;
import java.net.http.WebSocket;
import java.net.http.WebSocketHandshakeException;
import java.nio.file.Files;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

/**
 * The chat page's voice conversation through the real app: the composer offers it because the voice
 * module is there, and the page's WebSocket path takes the browser's own session — here the dev user,
 * authentication being off — in the namespace of the page, and only from the page's own origin.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "mindconnect.encryption.secret-key=test-key-32-characters-long-abcd",
        "mindconnect.auth.enabled=false",
        // On all interfaces, a process listening on 127.0.0.1 with the same port would get the requests.
        "server.address=127.0.0.1"
})
class VoiceInTheBrowserTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    @DynamicPropertySource
    static void tempDataDir(DynamicPropertyRegistry registry) {
        try {
            var dir = Files.createTempDirectory("mc-voice-browser-test");
            registry.add("mindconnect.data.base-dir", dir::toString);
            registry.add("mindconnect.tools.base-dir", dir::toString);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @LocalServerPort int port;
    @Autowired TestRestTemplate rest;
    AgentManagement agents;
    @Autowired LocalManagementRuntime runtime;
    @Autowired ThreadBoundScopeSupplier scope;

    @Autowired
    void askTheRuntime(LocalManagementRuntime runtime) {
        agents = runtime.agentManagement();
    }

    @Test
    void the_composer_offers_a_voice_conversation_on_the_browser_path() throws Exception {
        ManagedSession session = devUsersChat();

        String page = rest.getForObject("/chat/sessions/" + session.id().value(), String.class);

        assertThat(page).contains("mc-voice-conversation")
                .contains("/chat/voice?sessionId=" + session.id().value());
    }

    @Test
    void the_page_talks_in_its_chat_over_the_browser_path() throws Exception {
        ManagedSession session = devUsersChat();
        var frames = new LinkedBlockingQueue<String>();
        WebSocket socket = connect("http://127.0.0.1:" + port, frames).join();

        socket.sendText("{\"type\":\"start\",\"sessionId\":\"" + session.id().value() + "\"}", true).join();
        JsonNode ready = JSON.readTree(frames.poll(20, TimeUnit.SECONDS));

        assertThat(ready.path("type").asText()).as("frame %s", ready).isEqualTo("ready");
        assertThat(ready.path("sessionId").asText()).isEqualTo(session.id().value());
        socket.sendText("{\"type\":\"bye\"}", true).join();
    }

    /** A cookie travels with a cross-site handshake; the origin check is what keeps a foreign page out. */
    @Test
    void a_foreign_page_cannot_open_it() {
        Throwable refused = catchThrowable(() -> connect("https://evil.example", new LinkedBlockingQueue<>()).join());

        assertThat(refused).isInstanceOf(CompletionException.class)
                .cause().isInstanceOf(WebSocketHandshakeException.class);
        assertThat(((WebSocketHandshakeException) refused.getCause()).getResponse().statusCode()).isEqualTo(403);
    }

    @Test
    void the_connection_is_not_compressed_though_the_browser_asks_for_it() throws Exception {
        try (var socket = new Socket("127.0.0.1", port)) {
            socket.getOutputStream().write(("GET /chat/voice HTTP/1.1\r\nHost: 127.0.0.1:" + port
                    + "\r\nOrigin: http://127.0.0.1:" + port + "\r\nUpgrade: websocket\r\nConnection: Upgrade"
                    + "\r\nSec-WebSocket-Version: 13\r\nSec-WebSocket-Key: dGhlIHNhbXBsZSBub25jZQ=="
                    + "\r\nSec-WebSocket-Extensions: permessage-deflate; client_max_window_bits\r\n\r\n")
                    .getBytes(StandardCharsets.US_ASCII));
            var reader = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.US_ASCII));
            List<String> answer = new ArrayList<>();
            for (String line = reader.readLine(); line != null && !line.isEmpty(); line = reader.readLine()) {
                answer.add(line.toLowerCase(Locale.ROOT));
            }

            assertThat(answer.getFirst()).startsWith("http/1.1 101");
            assertThat(answer).noneMatch(line -> line.startsWith("sec-websocket-extensions"));
        }
    }

    private CompletableFuture<WebSocket> connect(String origin, LinkedBlockingQueue<String> frames) {
        return HttpClient.newHttpClient().newWebSocketBuilder()
                .header("Origin", origin)
                .buildAsync(URI.create("ws://127.0.0.1:" + port + "/chat/voice"), new WebSocket.Listener() {
                    private final StringBuilder text = new StringBuilder();

                    @Override
                    public CompletionStage<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
                        text.append(data);
                        if (last) {
                            frames.add(text.toString());
                            text.setLength(0);
                        }
                        webSocket.request(1);
                        return null;
                    }
                });
    }

    /** With authentication off every request runs as the dev user, in the default namespace. */
    private ManagedSession devUsersChat() throws Exception {
        ManagedAgent agent = scope.callIn(Scope.local(), () -> agents.getAgents().stream().findFirst().orElseThrow());
        return runtime.in(Scope.of(Namespace.DEFAULT, UserId.of("mc_user"))).sessionManagement()
                .createSession(agent.sessionSpec(UserId.of("mc_user")));
    }
}
