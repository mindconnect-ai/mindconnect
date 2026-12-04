package ai.mindconnect.agentrest.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import com.fasterxml.jackson.databind.ObjectMapper;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.jackson.IdJsonModule;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.LlmAnswer;
import ai.mindconnect.agent.loop.domain.LlmPrompt;
import ai.mindconnect.agent.loop.domain.ModelSettings;
import ai.mindconnect.agent.loop.domain.PermissionRule;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.TurnStreamEvent;
import ai.mindconnect.agent.loop.domain.Usage;
import ai.mindconnect.agent.loop.port.out.ModelGateway;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.loop.port.out.TurnEventListener;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.plugin.memory.MemoryCompaction;
import ai.mindconnect.agent.plugin.title.SessionTitleGeneratorPlugin;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.session.builder.SessionRuntimeBuilder;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionLifecycleEvent;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.domain.TurnRequest;
import ai.mindconnect.agent.session.port.in.SessionLifecycleListener;
import ai.mindconnect.agent.session.port.in.SessionRuntime;
import ai.mindconnect.agent.session.port.in.Subscription;
import ai.mindconnect.agent.session.port.in.TurnService;
import ai.mindconnect.agentrest.auth.SessionAccess;
import ai.mindconnect.agentrest.service.ChatOpening;
import ai.mindconnect.agentrest.service.SessionTurns;
import ai.mindconnect.agentrest.service.TurnFrameStream;
import ai.mindconnect.filestore.adapter.file.FilesystemFileStore;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.agent.session.port.in.TurnListener;

/**
 * The session stream on a real runtime: one connection stays open across a turn that waits for an
 * approval, the answer through the plain POST, the continuation, the turn's end and the next turn,
 * and only the session's deletion closes it; the chat's own turn stream ends where its turn waits.
 */
@Timeout(60)
class AgentApiControllerSessionStreamTest {

    private static final AgentDefinition OPERATOR = new AgentDefinition("operator", "Runs commands.", "You operate.",
            ModelSettings.ofModel("any"), List.of(ToolBinding.of("bash")), 5, Map.of());

    @TempDir
    Path dir;

    private final Deque<TurnMessage> script = new ArrayDeque<>();
    /** Why the model breaks off instead of answering; null while it answers. */
    private volatile String broken;
    private final ModelGateway model = new ModelGateway() {
        @Override
        public LlmAnswer ask(TurnId requestId, SessionId sessionId, LlmPrompt request, TurnEventListener events,
                             BooleanSupplier cancelRequested) {
            if (broken != null) {
                throw new IllegalStateException(broken);
            }
            synchronized (script) {
                TurnMessage message = script.isEmpty() ? TurnMessage.assistant("Done.") : script.pop();
                if (message.type() == TurnMessage.Type.ASSISTANT) {
                    // Written piece by piece, as a model that streams does.
                    events.onEvent(new TurnStreamEvent.TextDelta(message.text()));
                }
                return LlmAnswer.of(List.of(message), Usage.of(10, 1));
            }
        }

        @Override
        public void cancel(TurnId requestId) {
        }
    };
    private final TestCallers callers = new TestCallers();
    private final SessionManagement management = mock(SessionManagement.class);
    /** Whoever listens to what happens to the user's sessions: each open session stream. */
    private final List<SessionLifecycleListener> lifecycle = new java.util.concurrent.CopyOnWriteArrayList<>();
    private SessionRuntime runtime;
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        PluginRegistry registry = new DefaultPluginRegistry();
        registry.provide(SessionManagement.class, () -> management);
        runtime = new SessionRuntimeBuilder().registry(registry).modelGateway(model)
                .tool(Tool.of(new ToolDefinition("bash", "Runs bash.", Map.of("type", "object")), call -> "ran bash"))
                .permissionRule(PermissionRule.ask("bash"))
                .without(SessionTitleGeneratorPlugin.class)
                .build();
        // The chat submits through the management; here the runtime's turn service stands behind it.
        when(management.submit(any(), any())).thenAnswer(call ->
                registry.get(TurnService.class).submit(call.<TurnRequest>getArgument(0), call.<TurnListener>getArgument(1)));
        when(management.listen(any(), any())).thenAnswer(call -> {
            SessionLifecycleListener listener = call.getArgument(1);
            lifecycle.add(listener);
            return (Subscription) () -> lifecycle.remove(listener);
        });
        AgentApiController controller = new AgentApiController(
                ai.mindconnect.agent.management.directory.WorkingDirPolicy.unrestricted(),
                new SessionTurns(registry), new TurnFrameStream(registry), registry, mock(MemoryCompaction.class),
                mock(ChatOpening.class),
                new FilesystemFileStore(dir, ScopeSupplier.fixed(new Namespace("test")),
                        new JsonMapperFactory(List.of(new IdJsonModule()))),
                mock(SessionAccess.class), new ObjectMapper(), null);
        mvc = MockMvcBuilders.standaloneSetup(controller).setCustomArgumentResolvers(callers.resolver()).build();
        callers.actAs("alice");
    }

    @AfterEach
    void close() {
        runtime.close();
    }

    @Test
    void one_session_stream_carries_a_wait_the_answer_the_continuation_and_the_next_turn() throws Exception {
        Session session = runtime.open(SessionSpec.of(OPERATOR));
        String id = session.id().value();
        script.add(TurnMessage.toolCalls(List.of(ToolCall.of("c1", "bash", Map.of()))));
        script.add(TurnMessage.assistant("Ran it."));
        script.add(TurnMessage.assistant("Hello again."));
        MvcResult stream = mvc.perform(get("/api/sessions/{id}/stream", id))
                .andExpect(request().asyncStarted()).andReturn();
        assertThat(stream.getRequest().getAsyncContext().getTimeout()).as("no time limit closes it").isLessThanOrEqualTo(0);

        MvcResult turn = mvc.perform(post("/api/sessions/{id}/chat", id).contentType(MediaType.TEXT_PLAIN)
                .content("Run it.")).andExpect(request().asyncStarted()).andReturn();
        assertThat(turn.getRequest().getAsyncContext().getTimeout()).as("no time limit cuts a long turn")
                .isLessThanOrEqualTo(0);
        await(turn, content -> content.contains("\"type\":\"incomplete\""));
        awaitClosed(turn);
        assertThat(contentOf(turn)).as("the turn stream ends where its turn waits")
                .contains("\"type\":\"approval_requested\"").contains("\"forSession\":false")
                .doesNotContain("\"type\":\"done\"");
        await(stream, content -> content.contains("\"type\":\"approval_requested\""));

        // A client that comes now learns that the turn waits, and for what.
        MvcResult late = mvc.perform(get("/api/sessions/{id}/stream", id).param("afterSeq", lastSeq(stream)))
                .andExpect(request().asyncStarted()).andReturn();
        await(late, content -> content.contains("\"type\":\"attached\""));
        assertThat(contentOf(late)).contains("\"pendingApprovals\":[{").contains("\"callId\":\"c1\"")
                .as("whether allowing it for the session counts").contains("\"forSession\":false")
                .containsPattern("\"liveTurnId\":\"[^\"]+\"");

        mvc.perform(post("/api/sessions/{id}/approvals/{callId}", id, "c1").param("approved", "true"))
                .andExpect(status().isNoContent());
        await(stream, content -> content.contains("\"type\":\"done\""));

        mvc.perform(post("/api/sessions/{id}/chat", id).contentType(MediaType.TEXT_PLAIN).content("Hi again."))
                .andExpect(request().asyncStarted());
        await(stream, content -> count(content, "\"type\":\"done\"") == 2);

        String all = contentOf(stream);
        assertThat(all).containsSubsequence("\"type\":\"attached\"", "\"type\":\"approval_requested\"",
                "\"type\":\"approval_resolved\"", "\"type\":\"tool_call_result\"", "\"type\":\"done\"",
                "\"type\":\"done\"");
        assertThat(isClosed(stream)).as("still open after all of it").isFalse();
        assertThat(isClosed(late)).isFalse();

        lifecycle.forEach(listener -> listener.session(new SessionLifecycleEvent.Deleted(session.id())));
        awaitClosed(stream);
        awaitClosed(late);
        assertThat(lifecycle).as("a closed stream listens no more").isEmpty();
    }

    @Test
    void a_session_stream_without_deltas_carries_no_token_frame_and_the_answer_with_the_done_frame() throws Exception {
        Session session = runtime.open(SessionSpec.of(OPERATOR));
        String id = session.id().value();
        script.add(TurnMessage.assistant("Hello there."));
        MvcResult whole = mvc.perform(get("/api/sessions/{id}/stream", id))
                .andExpect(request().asyncStarted()).andReturn();
        MvcResult coarse = mvc.perform(get("/api/sessions/{id}/stream", id).param("deltas", "false"))
                .andExpect(request().asyncStarted()).andReturn();

        mvc.perform(post("/api/sessions/{id}/chat", id).contentType(MediaType.TEXT_PLAIN).content("Hi."))
                .andExpect(request().asyncStarted());
        await(whole, content -> content.contains("\"type\":\"done\""));
        await(coarse, content -> content.contains("\"type\":\"done\""));

        assertThat(contentOf(whole)).as("the answer in pieces, and whole with the end")
                .contains("\"type\":\"token\",\"text\":\"Hello there.\"")
                .contains("\"type\":\"done\",\"text\":\"Hello there.\"");
        assertThat(contentOf(coarse)).doesNotContain("\"type\":\"token\"").doesNotContain("\"type\":\"thinking\"")
                .containsSubsequence("\"type\":\"asking_llm\"", "\"type\":\"turn_usage\"",
                        "\"type\":\"done\",\"text\":\"Hello there.\"");
    }

    @Test
    void a_failed_turn_ends_its_stream_after_the_error_frame_and_hands_the_container_no_error() throws Exception {
        Session session = runtime.open(SessionSpec.of(OPERATOR));
        broken = "The model broke off";

        MvcResult turn = mvc.perform(post("/api/sessions/{id}/chat", session.id().value())
                .contentType(MediaType.TEXT_PLAIN).content("Run it.")).andExpect(request().asyncStarted()).andReturn();
        awaitClosed(turn);

        assertThat(contentOf(turn)).contains("\"type\":\"error\"").contains("The model broke off");
        assertThat(count(contentOf(turn), "\"type\":\"error\"")).as("told once").isEqualTo(1);
        // The request ends as one that was answered: an error handed on here would have the container
        // answer a second time, into a response that is an event stream already.
        mvc.perform(asyncDispatch(turn)).andExpect(status().isOk());
    }

    @Test
    void approving_has_no_stream_of_its_own() throws Exception {
        Session session = runtime.open(SessionSpec.of(OPERATOR));

        MvcResult answered = mvc.perform(post("/api/sessions/{id}/approvals/{callId}/continue",
                session.id().value(), "c1").param("approved", "true")).andExpect(status().isNotFound()).andReturn();

        assertThat(answered.getHandler()).as("no endpoint answers and streams").isNull();
    }

    private static String contentOf(MvcResult result) throws Exception {
        return result.getResponse().getContentAsString();
    }

    private static void await(MvcResult result, Predicate<String> told) throws Exception {
        long deadline = System.currentTimeMillis() + 10_000;
        while (!told.test(contentOf(result)) && System.currentTimeMillis() < deadline) {
            Thread.sleep(10);
        }
        assertThat(told).as("told on the stream: %s", contentOf(result)).accepts(contentOf(result));
    }

    private static void awaitClosed(MvcResult result) throws Exception {
        long deadline = System.currentTimeMillis() + 10_000;
        while (!isClosed(result) && System.currentTimeMillis() < deadline) {
            Thread.sleep(10);
        }
        assertThat(isClosed(result)).as("closed").isTrue();
    }

    /** A stream that ends, however, hands the request back to the container: the mock's async context tells it. */
    private static boolean isClosed(MvcResult result) {
        return ((org.springframework.mock.web.MockAsyncContext) result.getRequest().getAsyncContext())
                .getDispatchedPath() != null;
    }

    private static String lastSeq(MvcResult result) throws Exception {
        Matcher seq = Pattern.compile("\"seq\":(\\d+)").matcher(contentOf(result));
        String last = "0";
        while (seq.find()) {
            last = seq.group(1);
        }
        return last;
    }

    private static int count(String content, String part) {
        return content.split(Pattern.quote(part), -1).length - 1;
    }
}
