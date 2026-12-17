package ai.mindconnect.agent.voice.websocket;

import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessDeniedException;
import ai.mindconnect.agent.access.domain.AccessPrincipal;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.voice.VoiceConfig;
import ai.mindconnect.agent.voice.VoiceContext;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Commands arrive in pieces and are put together to their limit, and a refusal of the access policy
 * is told as an error event on a connection that stays open — worded as the REST API words it.
 */
class VoiceWebSocketHandlerTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    private final List<JsonNode> events = new ArrayList<>();
    private final List<String> closed = new ArrayList<>();
    private final WebSocketSession session = session();
    private final VoiceWebSocketHandler handler = new VoiceWebSocketHandler(new VoiceContext(
            null, refusingRuntime(), null, null, null, null,
            ScopeSupplier.local(), new VoiceConfig("speech-to-text", "text-to-speech", "de", 1024, VoiceConfig.MIN_CONFIDENCE)), JSON);

    @BeforeEach
    void connect() {
        handler.afterConnectionEstablished(session);
    }

    @Test
    void messages_are_taken_in_pieces_so_the_container_keeps_no_buffer_of_an_utterance() {
        assertThat(handler.supportsPartialMessages()).isTrue();
    }

    @Test
    void an_agent_the_caller_may_not_use_is_forbidden_and_the_connection_stays() throws Exception {
        handler.handleMessage(session, new TextMessage("{\"type\":\"start\",\"agentId\":\"a1\"}"));

        assertThat(events).singleElement().satisfies(event -> {
            assertThat(event.path("type").asText()).isEqualTo("error");
            assertThat(event.path("code").asText()).isEqualTo("forbidden");
        });
        assertThat(closed).isEmpty();
    }

    @Test
    void a_session_the_caller_may_not_see_is_not_found() throws Exception {
        handler.handleMessage(session, new TextMessage("{\"type\":\"start\",\"sessionId\":\"s9\"}"));

        assertThat(events).singleElement().satisfies(event -> {
            assertThat(event.path("code").asText()).isEqualTo("not_found");
            assertThat(event.path("message").asText()).isEqualTo("No such session");
        });
    }

    @Test
    void a_hush_or_resume_before_any_turn_is_read_and_changes_nothing() throws Exception {
        handler.handleMessage(session, new TextMessage("{\"type\":\"hush\"}"));
        handler.handleMessage(session, new TextMessage("{\"type\":\"resume\"}"));

        assertThat(events).isEmpty();
        assertThat(closed).isEmpty();
    }

    @Test
    void what_the_client_reports_is_read_and_answered_with_nothing_even_before_the_start() throws Exception {
        handler.handleMessage(session, new TextMessage("{\"type\":\"client_event\",\"event\":\"playback_failed\","
                + "\"sequence\":2,\"reason\":\"NotAllowedError\"}"));
        handler.handleMessage(session, new TextMessage("{\"type\":\"client_event\",\"event\":\"page_hidden\"}"));

        assertThat(events).isEmpty();
        assertThat(closed).isEmpty();
    }

    @Test
    void a_client_event_that_names_no_event_is_a_bad_message_and_the_connection_stays() throws Exception {
        handler.handleMessage(session, new TextMessage("{\"type\":\"client_event\"}"));
        handler.handleMessage(session, new TextMessage("{\"type\":\"client_event\",\"event\":\" \"}"));

        assertThat(events).extracting(event -> event.path("code").asText())
                .containsExactly("bad_message", "bad_message");
        assertThat(closed).isEmpty();
    }

    @Test
    void a_message_of_a_type_the_server_does_not_know_is_a_bad_message_and_the_connection_stays() throws Exception {
        handler.handleMessage(session, new TextMessage("{\"type\":\"something_new\",\"x\":1}"));

        assertThat(events).singleElement()
                .satisfies(event -> assertThat(event.path("code").asText()).isEqualTo("bad_message"));
        assertThat(closed).isEmpty();
    }

    @Test
    void a_command_in_pieces_is_read_once_its_last_piece_is_in() throws Exception {
        handler.handleMessage(session, new TextMessage("{\"type\":\"start\",", false));
        assertThat(events).isEmpty();

        handler.handleMessage(session, new TextMessage("\"sessionId\":\"s9\"}", true));

        assertThat(events).singleElement()
                .satisfies(event -> assertThat(event.path("code").asText()).isEqualTo("not_found"));
    }

    @Test
    void a_command_that_is_too_long_is_dropped_and_the_next_one_is_read() throws Exception {
        String piece = "x".repeat(8 * 1024);
        for (int i = 0; i < 8; i++) {
            handler.handleMessage(session, new TextMessage(piece, false));
        }
        handler.handleMessage(session, new TextMessage(piece, true));
        handler.handleMessage(session, new TextMessage("{\"type\":\"cancel\"}"));
        handler.handleMessage(session, new TextMessage("{\"type\":\"text\",\"text\":\"Hallo\"}"));

        assertThat(events).extracting(event -> event.path("code").asText())
                .containsExactly("message_too_long", "not_started");
    }

    /**
     * An error the handler answers itself waits behind a frame that is still being written, as a turn's
     * frames do: two writes at once on one WebSocket session break the connection.
     */
    @Test
    void an_error_answered_while_a_frame_is_being_written_waits_for_it() throws Exception {
        var writing = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var inside = new AtomicInteger();
        var mostAtOnce = new AtomicInteger();
        List<String> sent = new CopyOnWriteArrayList<>();
        WebSocketSession slow = session("c2", message -> {
            mostAtOnce.accumulateAndGet(inside.incrementAndGet(), Math::max);
            writing.countDown();
            release.await(5, TimeUnit.SECONDS);
            sent.add(JSON.readTree(message.getPayload()).path("code").asText());
            inside.decrementAndGet();
        });
        handler.afterConnectionEstablished(slow);
        // The conversation's own frame: not started, written on the turn's side and held there.
        Thread turnSide = Thread.ofVirtual().start(() -> {
            try {
                handler.handleMessage(slow, new TextMessage("{\"type\":\"text\",\"text\":\"Hallo\"}"));
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        });
        assertThat(writing.await(5, TimeUnit.SECONDS)).isTrue();

        handler.handleMessage(slow, new TextMessage("not json"));
        release.countDown();
        turnSide.join(5_000);

        assertThat(mostAtOnce.get()).isEqualTo(1);
        assertThat(sent).containsExactly("not_started", "bad_message");
    }

    /** What a test session does with a text frame. */
    private interface Writer {
        void write(TextMessage message) throws Exception;
    }

    private WebSocketSession session() {
        return session("c1", message -> events.add(JSON.readTree(message.getPayload())));
    }

    private WebSocketSession session(String id, Writer writer) {
        Map<String, Object> attributes = new HashMap<>();
        attributes.put(VoiceHandshakeInterceptor.USER, UserId.of("ann"));
        attributes.put(VoiceHandshakeInterceptor.SCOPE, ScopeSupplier.local().get());
        return (WebSocketSession) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[]{WebSocketSession.class}, (proxy, method, args) -> switch (method.getName()) {
                    case "getId" -> id;
                    case "getAttributes" -> attributes;
                    case "isOpen" -> true;
                    case "getExtensions" -> List.of();
                    case "getHandshakeHeaders" -> new HttpHeaders();
                    case "sendMessage" -> {
                        writer.write((TextMessage) args[0]);
                        yield null;
                    }
                    case "close" -> {
                        closed.add("closed");
                        yield null;
                    }
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "equals" -> proxy == args[0];
                    case "toString" -> "session of the test";
                    default -> null;
                });
    }

    /**
     * The access policy lets the caller see the agent but not start a session on it, and hides every session: the
     * checked session management refuses the start and finds no session.
     */
    private static ManagementRuntime refusingRuntime() {
        ManagedAgent agent = new ManagedAgent(AgentId.of("a1"), AgentDefinition.of("a1", "model"), Optional.empty(),
                Optional.empty(), Optional.empty(), ManagedAgent.Status.ACTIVE, Optional.empty(), Optional.empty(), 1);
        AgentManagement agents = only(AgentManagement.class, (method, args) -> switch (method.getName()) {
            case "findAgentById" -> Optional.of(agent);
            default -> throw new UnsupportedOperationException(method.getName());
        });
        SessionManagement sessions = only(SessionManagement.class, (method, args) -> switch (method.getName()) {
            case "findSession" -> Optional.empty();
            case "createSession" -> throw new AccessDeniedException(
                    AccessPrincipal.of(ScopeSupplier.local().get().withUser(((SessionSpec) args[0]).userId())),
                    AccessAction.USE, AccessResource.Agent.of(agent.id().value()));
            default -> throw new UnsupportedOperationException(method.getName());
        });
        return only(ManagementRuntime.class, (method, args) -> switch (method.getName()) {
            case "agentManagement" -> agents;
            case "sessionManagement" -> sessions;
            default -> throw new UnsupportedOperationException(method.getName());
        });
    }

    private interface Answer {
        Object answer(java.lang.reflect.Method method, Object[] args) throws Throwable;
    }

    private static <T> T only(Class<T> type, Answer answer) {
        return type.cast(Proxy.newProxyInstance(VoiceWebSocketHandlerTest.class.getClassLoader(), new Class<?>[]{type},
                (proxy, method, args) -> answer.answer(method, args)));
    }
}
