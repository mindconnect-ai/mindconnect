package ai.mindconnect.agent.admin;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.io.ByteArrayInputStream;
import java.nio.file.Files;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.ui.endpoint.UiSession;
import ai.mindconnect.agent.management.attachment.SessionAttachmentService;
import ai.mindconnect.agent.chat.ui.ChatUi;
import ai.mindconnect.agent.chat.ui.stream.RunningTurnStreamRegistry;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.scope.ThreadBoundScopeSupplier;
import ai.mindconnect.agent.ui.shared.SessionOwnership;

/**
 * The chat's UI endpoints over HTTP in the admin app: its pages come in the admin shell, a chat of someone else is
 * not found on any of its addresses, the live stream of one's own chat opens as an event stream with the headers
 * the client reads, a file of one's chat is shown cached, a stream is stopped with 204 and an upload above the
 * limits comes back as a toast.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        // The admin's own frame and sign-in, which the app shell replaces where it is on.
        "shell.enabled=false",
        "mindconnect.encryption.secret-key=test-key-32-characters-long-abcd",
        "mindconnect.auth.enabled=false",
        "server.address=127.0.0.1",
        "spring.servlet.multipart.max-file-size=1KB",
        "spring.servlet.multipart.max-request-size=2KB"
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
    SessionManagement sessions;
    @Autowired LocalManagementRuntime runtime;
    @Autowired ChatUi chatUi;
    @Autowired ThreadBoundScopeSupplier scope;

    @Autowired
    void askTheRuntime(LocalManagementRuntime runtime) {
        sessions = runtime.sessionManagement();
    }
    @LocalServerPort int port;

    @Test
    void the_chat_home_comes_in_the_admin_shell() {
        ResponseEntity<String> home = rest.getForEntity("/chat", String.class);
        assertThat(home.getStatusCode().value()).isEqualTo(200);
        assertThat(home.getBody()).contains("admin-layout", "chat-");
    }

    @Test
    void someone_elses_chat_is_not_found_on_its_page_its_actions_and_its_stream() throws Exception {
        ManagedSession foreign = chatOf(SOMEONE_ELSE);
        String id = foreign.id().value();

        assertThat(rest.getForEntity("/chat/sessions/" + id, String.class).getStatusCode().value()).isEqualTo(404);
        assertThat(rest.postForEntity("/chat/sessions/" + id + "/tools?tool=bash&state=ON", null, String.class)
                .getStatusCode().value()).isEqualTo(404);
        assertThat(rest.exchange("/chat/sessions/" + id + "/chat", HttpMethod.DELETE, null, String.class)
                .getStatusCode().value()).isEqualTo(404);
        assertThat(open(SessionOwnership.channelOf(foreign.id())).statusCode()).isEqualTo(404);
    }

    @Test
    void every_action_on_someone_elses_chat_is_not_found() throws Exception {
        String chat = "/chat/sessions/" + chatOf(SOMEONE_ELSE).id().value();
        java.util.Map<String, Object> said = java.util.Map.of("message", "hi");
        java.util.List<java.util.Map.Entry<String, String>> calls = java.util.List.of(
                java.util.Map.entry("GET", "/rename"), java.util.Map.entry("POST", "/rename"),
                java.util.Map.entry("POST", "/delete"), java.util.Map.entry("POST", "/fork-on-current-agent"),
                java.util.Map.entry("POST", "/fork-as-child"), java.util.Map.entry("POST", "/messages"),
                java.util.Map.entry("POST", "/interruptions/answer?interruptionId=call_1"),
                java.util.Map.entry("POST", "/messages/1/regenerate"),
                java.util.Map.entry("DELETE", "/messages?fromSeq=1&toSeq=2"),
                java.util.Map.entry("POST", "/steer"), java.util.Map.entry("POST", "/queue"),
                java.util.Map.entry("DELETE", "/waiting-messages/m1"),
                java.util.Map.entry("GET", "/attach-dialog"), java.util.Map.entry("DELETE", "/chat-files?name=a.txt"),
                java.util.Map.entry("GET", "/tool-results/m1"), java.util.Map.entry("GET", "/directories-dialog"),
                java.util.Map.entry("POST", "/directories/use"), java.util.Map.entry("POST", "/directories/remove?path=/tmp"),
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

    @Test
    void the_chat_home_answers_the_same_with_a_trailing_slash() {
        ResponseEntity<String> home = rest.getForEntity("/chat/", String.class);
        assertThat(home.getStatusCode().value()).isEqualTo(200);
        assertThat(home.getBody()).contains("admin-layout", "chat-");
    }

    @Test
    void a_file_of_ones_own_chat_is_shown_in_place_and_cached_and_nobody_elses_is() throws Exception {
        ManagedSession own = chatOf(DEV_USER);
        ManagedSession foreign = chatOf(SOMEONE_ELSE);
        byte[] pixel = {(byte) 0x89, 'P', 'N', 'G'};
        String fileId = runtime.in(Scope.of(Namespace.DEFAULT, DEV_USER)).get(SessionAttachmentService.class)
                .upload(own.id(), "dot.png", "image/png", new ByteArrayInputStream(pixel),
                        SessionAttachmentService.Indexing.NONE).file().id().value();

        ResponseEntity<byte[]> content = rest.getForEntity(
                "/chat/sessions/" + own.id().value() + "/chat-files/" + fileId + "/content", byte[].class);

        assertThat(content.getStatusCode().value()).isEqualTo(200);
        assertThat(content.getBody()).isEqualTo(pixel);
        assertThat(content.getHeaders().getFirst(HttpHeaders.CACHE_CONTROL)).isEqualTo("private, max-age=3600");
        assertThat(content.getHeaders().getFirst(HttpHeaders.CONTENT_DISPOSITION)).startsWith("inline");
        assertThat(content.getHeaders().getContentType()).isEqualTo(MediaType.IMAGE_PNG);
        assertThat(rest.getForEntity("/chat/sessions/" + foreign.id().value() + "/chat-files/" + fileId
                + "/content", String.class).getStatusCode().value()).isEqualTo(404);
    }

    @Test
    void a_stream_of_ones_own_chat_is_listed_and_stopped_with_204_and_nobody_elses_is_not_found() throws Exception {
        String own = SessionOwnership.channelOf(chatOf(DEV_USER).id());
        String foreign = SessionOwnership.channelOf(chatOf(SOMEONE_ELSE).id());
        AtomicBoolean stopped = new AtomicBoolean();
        var ownHandle = new RunningTurnStreamRegistry.Handle(own, null, "Agent", "/chat", Instant.now(), () -> stopped.set(true));
        var foreignHandle = new RunningTurnStreamRegistry.Handle(foreign, null, "Agent", "/chat", Instant.now(), () -> { });
        var runningTurnStreamRegistry = chatUi.runningTurnStreamRegistry();
        runningTurnStreamRegistry.register(ownHandle);
        runningTurnStreamRegistry.register(foreignHandle);
        try {
            String listed = rest.getForObject("/chat/streams", String.class);
            assertThat(listed).contains(own).doesNotContain(foreign);
            assertThat(rest.exchange("/chat/streams/" + foreign, HttpMethod.DELETE, null, String.class)
                    .getStatusCode().value()).isEqualTo(404);
            assertThat(rest.exchange("/chat/streams/" + own, HttpMethod.DELETE, null, String.class)
                    .getStatusCode().value()).isEqualTo(204);
            assertThat(stopped).isTrue();
        } finally {
            runningTurnStreamRegistry.deregister(ownHandle);
            runningTurnStreamRegistry.deregister(foreignHandle);
        }
    }

    @Test
    void an_upload_above_the_limits_comes_back_as_a_toast() throws Exception {
        String chat = "/chat/sessions/" + chatOf(DEV_USER).id().value() + "/chat-files";
        var form = new LinkedMultiValueMap<String, Object>();
        form.add("chat-attach", new ByteArrayResource(new byte[4096]) {
            @Override
            public String getFilename() {
                return "big.txt";
            }
        });
        var headers = new HttpHeaders();
        headers.setContentType(MediaType.MULTIPART_FORM_DATA);

        ResponseEntity<String> answer = rest.postForEntity(chat, new HttpEntity<>(form, headers), String.class);

        assertThat(answer.getStatusCode().value()).isEqualTo(200);
        assertThat(answer.getBody()).contains("Upload failed", "Upload too large", "1 KB per file");
    }

    /** The admin pages' live user stream is mounted like the chat's: same URL, the same headers. */
    @Test
    void the_admin_user_stream_opens_with_the_headers_the_client_reads() throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/admin/stream"))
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

    @Test
    void ones_own_chat_is_in_the_menu_of_the_next_admin_page_and_someone_elses_is_not() throws Exception {
        assertThat(rest.postForEntity("/chat/sessions", null, String.class).getStatusCode().value()).isEqualTo(200);
        scope.callIn(Scope.of(Namespace.DEFAULT, SOMEONE_ELSE),
                () -> chatUi.chatSessionUiService().createSession(SOMEONE_ELSE, UiSession.inMemory()));

        String adminPage = rest.getForEntity("/admin/profile", String.class).getBody();

        assertThat(chatsOf(DEV_USER)).isNotEmpty().allSatisfy(chat -> assertThat(adminPage).contains(chat));
        assertThat(chatsOf(SOMEONE_ELSE)).isNotEmpty().allSatisfy(chat -> assertThat(adminPage).doesNotContain(chat));
        assertThat(adminPage).contains("New chat");
    }

    private List<String> chatsOf(UserId user) throws Exception {
        return scope.callIn(Scope.local(), () -> sessions.getSessions(user).stream()
                .filter(session -> ManagedSession.CHAT.equals(session.type()))
                .map(session -> "/chat/sessions/" + session.id().value()).toList());
    }

    private ManagedSession chatOf(UserId user) throws Exception {
        return scope.callIn(Scope.local(), () -> sessions.createSession(SessionSpec.of(user,
                AgentDefinition.of("endpoint-test", "any").withDescription("Tests.").withInstructions("You test."))));
    }

    private HttpResponse<InputStream> open(String channel) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(
                        URI.create("http://127.0.0.1:" + port + "/chat/streams/" + channel + "/sse?lastSeq=0"))
                .header("Accept", "text/event-stream").GET().build();
        return HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofInputStream());
    }
}
