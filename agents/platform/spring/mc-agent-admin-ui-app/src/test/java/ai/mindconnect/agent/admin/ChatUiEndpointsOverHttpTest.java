package ai.mindconnect.agent.admin;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.scope.ThreadBoundScopeSupplier;
import ai.mindconnect.agent.ui.shared.SessionOwnership;

/**
 * The chat's UI endpoints over HTTP in the admin app: its pages come in the admin shell, a chat of someone else is
 * not found on any of its addresses, and the live stream of one's own chat opens as an event stream with the
 * headers the client reads.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "mindconnect.encryption.secret-key=test-key-32-characters-long-abcd",
        "mindconnect.auth.enabled=false",
        "server.address=127.0.0.1"
})
class ChatUiEndpointsOverHttpTest {

    private static final UserId DEV_USER = UserId.of("mc_user");
    private static final UserId SOMEONE_ELSE = UserId.of("someone-else");

    @DynamicPropertySource
    static void tempDataDir(DynamicPropertyRegistry registry) {
        try {
            var dir = Files.createTempDirectory("mc-chat-endpoints-test");
            registry.add("mindconnect.data.base-dir", dir::toString);
            registry.add("mindconnect.tools.base-dir", dir::toString);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Autowired TestRestTemplate rest;
    @Autowired SessionManagement sessions;
    @Autowired ThreadBoundScopeSupplier scope;
    @LocalServerPort int port;

    @Test
    void the_chat_home_with_and_without_the_trailing_slash_comes_in_the_admin_shell() {
        for (String path : new String[] {"/chat/api", "/chat/api/"}) {
            ResponseEntity<String> home = rest.getForEntity(path, String.class);
            assertThat(home.getStatusCode().value()).as(path).isEqualTo(200);
            assertThat(home.getBody()).as(path).contains("admin-layout", "chat-");
        }
    }

    @Test
    void someone_elses_chat_is_not_found_on_its_page_its_actions_and_its_stream() throws Exception {
        ManagedSession foreign = chatOf(SOMEONE_ELSE);
        String id = foreign.id().value();

        assertThat(rest.getForEntity("/chat/api/sessions/" + id, String.class).getStatusCode().value()).isEqualTo(404);
        assertThat(rest.postForEntity("/chat/api/sessions/" + id + "/tools?tool=bash&state=ON", null, String.class)
                .getStatusCode().value()).isEqualTo(404);
        assertThat(rest.exchange("/chat/api/sessions/" + id + "/chat", HttpMethod.DELETE, null, String.class)
                .getStatusCode().value()).isEqualTo(404);
        assertThat(open(SessionOwnership.channelOf(foreign.id())).statusCode()).isEqualTo(404);
    }

    @Test
    void every_action_on_someone_elses_chat_is_not_found() throws Exception {
        String chat = "/chat/api/sessions/" + chatOf(SOMEONE_ELSE).id().value();
        java.util.Map<String, Object> said = java.util.Map.of("message", "hi");
        java.util.List<java.util.Map.Entry<String, String>> calls = java.util.List.of(
                java.util.Map.entry("GET", "/rename"), java.util.Map.entry("POST", "/rename"),
                java.util.Map.entry("POST", "/delete"), java.util.Map.entry("POST", "/start-on-current-agent"),
                java.util.Map.entry("POST", "/fork-as-child"), java.util.Map.entry("POST", "/chat/stream"),
                java.util.Map.entry("POST", "/interruptions/answer?interruptionId=call_1"),
                java.util.Map.entry("POST", "/messages/1/regenerate"),
                java.util.Map.entry("DELETE", "/messages?fromSeq=1&toSeq=2"),
                java.util.Map.entry("POST", "/steer"), java.util.Map.entry("POST", "/queue"),
                java.util.Map.entry("DELETE", "/waiting-messages/m1"),
                java.util.Map.entry("GET", "/attach-dialog"), java.util.Map.entry("DELETE", "/chat-files?file=a.txt"),
                java.util.Map.entry("GET", "/tool-results/m1"), java.util.Map.entry("GET", "/dirs-dialog"),
                java.util.Map.entry("POST", "/dirs/use"), java.util.Map.entry("POST", "/dirs/remove?path=/tmp"),
                java.util.Map.entry("GET", "/tools-dialog"), java.util.Map.entry("GET", "/subagents-dialog"),
                java.util.Map.entry("GET", "/subagents/test-dialog?agent=a"),
                java.util.Map.entry("POST", "/subagents/test?agent=a"), java.util.Map.entry("GET", "/settings"));
        for (var call : calls) {
            var request = new org.springframework.http.HttpEntity<>(said);
            assertThat(rest.exchange(chat + call.getValue(), HttpMethod.valueOf(call.getKey()), request, String.class)
                    .getStatusCode().value()).as(call.getKey() + " " + call.getValue()).isEqualTo(404);
        }
    }

    @Test
    void the_stream_of_ones_own_chat_opens_with_the_headers_the_client_reads() throws Exception {
        ManagedSession own = chatOf(DEV_USER);
        String channel = SessionOwnership.channelOf(own.id());

        HttpResponse<InputStream> stream = open(channel);
        try (InputStream body = stream.body()) {
            assertThat(stream.statusCode()).isEqualTo(200);
            assertThat(stream.headers().firstValue("Content-Type")).hasValueSatisfying(
                    type -> assertThat(type).startsWith("text/event-stream"));
            assertThat(stream.headers().firstValue("Sui-Stream-Channel")).contains(channel);
            assertThat(stream.headers().firstValue("Sui-Stream-Label")).contains("Agent");
            assertThat(stream.headers().firstValue("Sui-Stream-Return-Href")).contains("");
        }
    }

    /** The admin pages' live user stream is mounted like the chat's: same URL, the same headers. */
    @Test
    void the_admin_user_stream_opens_with_the_headers_the_client_reads() throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/admin/api/stream"))
                .header("Accept", "text/event-stream").GET().build();
        HttpResponse<InputStream> stream = HttpClient.newHttpClient().send(request,
                HttpResponse.BodyHandlers.ofInputStream());
        try (InputStream body = stream.body()) {
            assertThat(stream.statusCode()).isEqualTo(200);
            assertThat(stream.headers().firstValue("Content-Type")).hasValueSatisfying(
                    type -> assertThat(type).startsWith("text/event-stream"));
            assertThat(stream.headers().firstValue("Sui-Stream-Channel")).contains("user-stream");
            assertThat(stream.headers().firstValue("Sui-Stream-Label")).contains("Live updates");
        }
    }

    private ManagedSession chatOf(UserId user) throws Exception {
        return scope.callIn(Scope.local(), () -> sessions.createSession(SessionSpec.of(user,
                AgentDefinition.of("endpoint-test", "any").withDescription("Tests.").withInstructions("You test."))));
    }

    private HttpResponse<InputStream> open(String channel) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(
                        URI.create("http://127.0.0.1:" + port + "/chat/api/streams/" + channel + "/sse?from=0"))
                .header("Accept", "text/event-stream").GET().build();
        return HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofInputStream());
    }
}
