package ai.mindconnect.agent.api.rest.controller;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.api.rest.config.HostJson;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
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
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.LlmAnswer;
import ai.mindconnect.agent.loop.domain.LlmPrompt;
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
import ai.mindconnect.agent.management.domain.ManagedMessage;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.plugin.title.SessionTitleGeneratorPlugin;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.session.builder.SessionRuntimeBuilder;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionLifecycleEvent;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.port.in.SessionLifecycleListener;
import ai.mindconnect.agent.session.port.in.SessionRuntime;
import ai.mindconnect.agent.session.port.in.Subscription;
import ai.mindconnect.agent.session.port.out.SessionStore;
import ai.mindconnect.agent.management.port.in.ManagedSessionHandle;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * The session stream and the interruptions of a session on a real runtime: one connection stays open
 * across a turn that waits for an answer, the answer through the plain POST, the continuation, the
 * turn's end and the next turn, and only the session's deletion closes it; the chat's own turn stream
 * ends where its turn waits. What a call asks — an approval, a question to the user — is told, listed
 * and answered in one shape.
 */
@Timeout(60)
class SessionApiControllerStreamTest {

    private static final AgentDefinition OPERATOR = AgentDefinition.of("operator", "any")
            .withDescription("Runs commands.")
            .withInstructions("You operate.")
            .withToolBindings(ToolBinding.allOf("bash", "ask_user"))
            .withMaxRounds(5);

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
        when(management.listen(any(), any())).thenAnswer(call -> {
            SessionLifecycleListener listener = call.getArgument(1);
            lifecycle.add(listener);
            return (Subscription) () -> lifecycle.remove(listener);
        });
        when(management.getMessages(any())).thenAnswer(call -> registry.get(SessionStore.class)
                .getHistory(call.<SessionId>getArgument(0)).stream().map(ManagedMessage::of).toList());
        ManagementRuntime scoped = sessionsOf(runtime, management);
        when(scoped.scope()).thenReturn(Scope.of(new Namespace("test"), UserId.of("alice")));
        SessionApiController controller = new SessionApiController(scoped,
                new SessionSse(scoped, new TurnFrameStream(registry), HostJson.MAPPER));
        mvc = MockMvcBuilders.standaloneSetup(controller).setCustomArgumentResolvers(callers.resolver())
                .setMessageConverters(HostJson.converters())
                .setControllerAdvice(new ApiErrorAdvice()).build();
        callers.actAs("alice");
    }

    /** The session runtime's handles as the management runtime in the request's scope hands them out. */
    private static ManagementRuntime sessionsOf(SessionRuntime runtime, SessionManagement management) {
        ManagementRuntime scoped = mock(ManagementRuntime.class);
        ManagedSession alices = mock(ManagedSession.class);
        when(alices.userId()).thenReturn(UserId.of("alice"));
        when(scoped.openExistingSession(any())).thenAnswer(call -> runtime.openExistingSession(call.getArgument(0))
                .map(handle -> {
                    ManagedSessionHandle managed = mock(ManagedSessionHandle.class,
                            org.mockito.AdditionalAnswers.delegatesTo(handle));
                    org.mockito.Mockito.doReturn(alices).when(managed).getManagedSession();
                    return managed;
                }));
        when(scoped.sessionManagement()).thenReturn(management);
        when(scoped.turnService()).thenAnswer(call -> runtime.turnService());
        when(management.findSession(any())).thenAnswer(call -> runtime.sessionService()
                .findSession(call.<SessionId>getArgument(0)).map(found -> mock(ManagedSession.class)));
        return scoped;
    }

    @AfterEach
    void close() {
        runtime.close();
    }

    @Test
    void a_message_is_sent_as_json_only_and_anything_else_is_refused_with_an_api_error() throws Exception {
        Session session = runtime.sessionService().createSession(SessionSpec.of(OPERATOR));

        mvc.perform(post("/api/sessions/{id}/chat", session.id().value()).contentType(MediaType.TEXT_PLAIN)
                        .accept(MediaType.TEXT_EVENT_STREAM, MediaType.APPLICATION_JSON).content("Hello"))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.code").value("invalid"));
        mvc.perform(post("/api/sessions/{id}/chat", session.id().value()).param("message", "Hello"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("invalid"));
    }

    @Test
    void one_session_stream_carries_a_wait_the_answer_the_continuation_and_the_next_turn() throws Exception {
        Session session = runtime.sessionService().createSession(SessionSpec.of(OPERATOR));
        String id = session.id().value();
        script.add(TurnMessage.toolCalls(List.of(ToolCall.of("c1", "bash", Map.of()))));
        script.add(TurnMessage.assistant("Ran it."));
        script.add(TurnMessage.assistant("Hello again."));
        MvcResult stream = mvc.perform(get("/api/sessions/{id}/stream", id))
                .andExpect(request().asyncStarted()).andReturn();
        assertThat(stream.getRequest().getAsyncContext().getTimeout()).as("no time limit closes it").isLessThanOrEqualTo(0);

        MvcResult turn = mvc.perform(post("/api/sessions/{id}/chat", id).contentType(MediaType.APPLICATION_JSON)
                .content("{\"message\":\"Run it.\"}")).andExpect(request().asyncStarted()).andReturn();
        assertThat(turn.getRequest().getAsyncContext().getTimeout()).as("no time limit cuts a long turn")
                .isLessThanOrEqualTo(0);
        await(turn, content -> content.contains("\"type\":\"incomplete\""));
        awaitClosed(turn);
        assertThat(contentOf(turn)).as("the turn stream ends where its turn waits")
                .contains("\"type\":\"interruption_requested\"").contains("\"call\":{\"callId\":\"c1\"")
                .contains("\"kind\":\"tool_approval\"").contains("\"forSession\":false")
                .doesNotContain("\"type\":\"done\"");
        await(stream, content -> content.contains("\"type\":\"interruption_requested\""));

        // A client that comes now learns that the turn waits, and for what.
        MvcResult late = mvc.perform(get("/api/sessions/{id}/stream", id).param("lastSequence", lastSeq(stream)))
                .andExpect(request().asyncStarted()).andReturn();
        await(late, content -> content.contains("\"type\":\"attached\""));
        assertThat(contentOf(late)).containsSubsequence("\"interruptions\":[{", "\"callId\":\"c1\"")
                .as("whether allowing it for the session counts").contains("\"forSession\":false")
                .containsPattern("\"liveTurnId\":\"[^\"]+\"");

        mvc.perform(post("/api/sessions/{id}/interruptions/{interruptionId}/answer", id, "c1")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"approved\":true}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.notDelivered.length()").value(0))
                .andExpect(jsonPath("$.turns[0]").value(liveTurnOf(late)));
        await(stream, content -> content.contains("\"type\":\"done\""));

        mvc.perform(post("/api/sessions/{id}/chat", id).contentType(MediaType.APPLICATION_JSON).content("{\"message\":\"Hi again.\"}"))
                .andExpect(request().asyncStarted());
        await(stream, content -> count(content, "\"type\":\"done\"") == 2);

        String all = contentOf(stream);
        assertThat(all).containsSubsequence("\"type\":\"attached\"", "\"type\":\"interruption_requested\"",
                "\"type\":\"interruption_resolved\"", "\"type\":\"tool_call_result\"", "\"type\":\"done\"",
                "\"type\":\"done\"");
        assertThat(all).contains("\"status\":\"approved\"").contains("\"interruptionId\":\"c1\"");
        assertThat(isClosed(stream)).as("still open after all of it").isFalse();
        assertThat(isClosed(late)).isFalse();

        lifecycle.forEach(listener -> listener.session(new SessionLifecycleEvent.Deleted(session.id())));
        awaitClosed(stream);
        awaitClosed(late);
        assertThat(lifecycle).as("a closed stream listens no more").isEmpty();
    }

    @Test
    void both_streams_wrap_every_frame_and_number_an_event_alike_so_a_dropped_chat_goes_on_on_the_session_stream()
            throws Exception {
        Session session = runtime.sessionService().createSession(SessionSpec.of(OPERATOR));
        String id = session.id().value();
        script.add(TurnMessage.assistant("Hello there."));
        MvcResult stream = mvc.perform(get("/api/sessions/{id}/stream", id))
                .andExpect(request().asyncStarted()).andReturn();

        MvcResult turn = mvc.perform(post("/api/sessions/{id}/chat", id).contentType(MediaType.APPLICATION_JSON)
                .content("{\"message\":\"Hi.\"}")).andExpect(request().asyncStarted()).andReturn();
        awaitClosed(turn);
        await(stream, content -> content.contains("\"type\":\"done\""));

        List<String> turnFrames = frames(contentOf(turn));
        assertThat(turnFrames).allSatisfy(frame -> assertThat(frame).startsWith("{\"sequence\":")
                .containsPattern("\"turnId\":\"[^\"]+\",\"event\":\\{\"type\":"));
        assertThat(contentOf(stream)).startsWith("data:{\"event\":{\"type\":\"attached\"")
                .doesNotContain("\"run\"").doesNotContain("liveRun");
        String done = turnFrames.stream().filter(frame -> frame.contains("\"type\":\"done\"")).findFirst().orElseThrow();
        assertThat(frames(contentOf(stream))).as("the same event under the same number on the session stream")
                .contains(done);

        String token = turnFrames.stream().filter(frame -> frame.contains("\"type\":\"token\"")).findFirst().orElseThrow();
        MvcResult reattached = mvc.perform(get("/api/sessions/{id}/stream", id)
                .param("lastSequence", lastSeq(token))).andExpect(request().asyncStarted()).andReturn();
        await(reattached, content -> content.contains("\"type\":\"done\""));
        assertThat(frames(contentOf(reattached))).as("what came after the last frame the chat client saw")
                .doesNotContain(token).contains(done);
    }

    /** The JSON of every frame of an event stream. */
    private static List<String> frames(String content) {
        return content.lines().filter(line -> line.startsWith("data:")).map(line -> line.substring(5)).toList();
    }

    private static String lastSeq(String frame) {
        Matcher seq = Pattern.compile("\"sequence\":(\\d+)").matcher(frame);
        assertThat(seq.find()).isTrue();
        return seq.group(1);
    }

    @Test
    void a_session_stream_without_deltas_carries_no_token_frame_and_the_answer_with_the_done_frame() throws Exception {
        Session session = runtime.sessionService().createSession(SessionSpec.of(OPERATOR));
        String id = session.id().value();
        script.add(TurnMessage.assistant("Hello there."));
        MvcResult whole = mvc.perform(get("/api/sessions/{id}/stream", id))
                .andExpect(request().asyncStarted()).andReturn();
        MvcResult coarse = mvc.perform(get("/api/sessions/{id}/stream", id).param("deltas", "false"))
                .andExpect(request().asyncStarted()).andReturn();

        mvc.perform(post("/api/sessions/{id}/chat", id).contentType(MediaType.APPLICATION_JSON).content("{\"message\":\"Hi.\"}"))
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
        Session session = runtime.sessionService().createSession(SessionSpec.of(OPERATOR));
        broken = "The model broke off";

        MvcResult turn = mvc.perform(post("/api/sessions/{id}/chat", session.id().value())
                .contentType(MediaType.APPLICATION_JSON).content("{\"message\":\"Run it.\"}")).andExpect(request().asyncStarted()).andReturn();
        awaitClosed(turn);

        assertThat(contentOf(turn)).contains("\"type\":\"error\"").contains("The model broke off");
        assertThat(count(contentOf(turn), "\"type\":\"error\"")).as("told once").isEqualTo(1);
        // The request ends as one that was answered: an error handed on here would have the container
        // answer a second time, into a response that is an event stream already.
        mvc.perform(asyncDispatch(turn)).andExpect(status().isOk());
    }

    @Test
    void a_question_to_the_user_is_listed_with_its_text_answered_in_words_and_the_reply_is_the_calls_result()
            throws Exception {
        Session session = runtime.sessionService().createSession(SessionSpec.of(OPERATOR));
        String id = session.id().value();
        script.add(TurnMessage.toolCalls(List.of(ToolCall.of("q1", "ask_user", Map.of("question", "Which city?")))));
        script.add(TurnMessage.assistant("Berlin it is."));
        MvcResult stream = mvc.perform(get("/api/sessions/{id}/stream", id))
                .andExpect(request().asyncStarted()).andReturn();

        MvcResult turn = mvc.perform(post("/api/sessions/{id}/chat", id).contentType(MediaType.APPLICATION_JSON)
                .content("{\"message\":\"Weather?\"}")).andExpect(request().asyncStarted()).andReturn();
        awaitClosed(turn);

        assertThat(contentOf(turn)).as("asked on the turn's stream, with what a client draws and answers")
                .containsSubsequence("\"type\":\"interruption_requested\"", "\"interruption\":{",
                        "\"kind\":\"user_input\"", "\"callId\":\"q1\"", "\"toolName\":\"ask_user\"",
                        "\"question\":\"Which city?\"")
                .as("and listed where the stream ends")
                .containsSubsequence("\"type\":\"incomplete\"", "\"interruptions\":[{", "\"callId\":\"q1\"",
                        "\"question\":\"Which city?\"");
        mvc.perform(get("/api/sessions/{id}/interruptions", id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].id").value("q1"))
                .andExpect(jsonPath("$.data[0].call.callId").value("q1"))
                .andExpect(jsonPath("$.data[0].kind").value("user_input"))
                .andExpect(jsonPath("$.data[0].call.toolName").value("ask_user"))
                .andExpect(jsonPath("$.data[0].details.question").value("Which city?"))
                .andExpect(jsonPath("$.data[0].sessionId").value(id))
                .andExpect(jsonPath("$.data[0].turnId").isNotEmpty())
                .andExpect(jsonPath("$.data[0].requestedAt").isNotEmpty());

        mvc.perform(post("/api/sessions/{id}/interruptions/{interruptionId}/answer", id, "q1")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"text\":\"Berlin\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.notDelivered.length()").value(0))
                .andExpect(jsonPath("$.turns.length()").value(1));

        await(stream, content -> content.contains("\"type\":\"done\""));
        assertThat(contentOf(stream)).containsSubsequence("\"type\":\"interruption_requested\"",
                "\"type\":\"interruption_resolved\"", "\"type\":\"tool_call_result\"", "\"type\":\"done\"")
                .contains("\"status\":\"answered\"").contains("\"interruptionId\":\"q1\"")
                .contains("\"toolName\":\"ask_user\",\"result\":\"Berlin\"")
                .contains("\"type\":\"done\",\"text\":\"Berlin it is.\"");
        mvc.perform(get("/api/sessions/{id}/interruptions", id)).andExpect(jsonPath("$.data.length()").value(0));
    }

    @Test
    void an_approval_for_the_session_is_remember_session_and_reads_back_so() throws Exception {
        Session session = runtime.sessionService().createSession(SessionSpec.of(OPERATOR));
        String id = session.id().value();
        script.add(TurnMessage.toolCalls(List.of(ToolCall.of("c1", "bash", Map.of()))));
        script.add(TurnMessage.assistant("Ran it."));
        MvcResult stream = mvc.perform(get("/api/sessions/{id}/stream", id))
                .andExpect(request().asyncStarted()).andReturn();
        MvcResult turn = mvc.perform(post("/api/sessions/{id}/chat", id).contentType(MediaType.APPLICATION_JSON)
                .content("{\"message\":\"Run it.\"}")).andExpect(request().asyncStarted()).andReturn();
        await(turn, content -> content.contains("\"type\":\"incomplete\""));

        mvc.perform(post("/api/sessions/{id}/interruptions/{interruptionId}/answer", id, "c1")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"approved\":true,\"remember\":true}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("invalid"))
                .andExpect(jsonPath("$.error").value("\"true\" is no value of \"remember\": one of [session]"));
        mvc.perform(post("/api/sessions/{id}/interruptions/{interruptionId}/answer", id, "c1")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"approved\":true,\"remember\":\"session\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.notDelivered.length()").value(0));

        await(stream, content -> content.contains("\"type\":\"done\""));
        mvc.perform(get("/api/sessions/{id}/messages", id))
                .andExpect(jsonPath("$.data[?(@.message.type == 'interruption')].message.metadata.answer.remember")
                        .value("session"));
    }

    @Test
    void an_answer_of_the_other_kind_is_a_conflict_and_the_question_stays_open() throws Exception {
        Session session = runtime.sessionService().createSession(SessionSpec.of(OPERATOR));
        String id = session.id().value();
        script.add(TurnMessage.toolCalls(List.of(ToolCall.of("c1", "bash", Map.of()),
                ToolCall.of("q1", "ask_user", Map.of("question", "Which city?")))));
        MvcResult turn = mvc.perform(post("/api/sessions/{id}/chat", id).contentType(MediaType.APPLICATION_JSON)
                .content("{\"message\":\"Go.\"}")).andExpect(request().asyncStarted()).andReturn();
        awaitClosed(turn);
        await(() -> openIds(id).equals(List.of("c1", "q1")));

        mvc.perform(post("/api/sessions/{id}/interruptions/{interruptionId}/answer", id, "q1")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"approved\":true}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").isNotEmpty())
                .andExpect(jsonPath("$.code").value("wrong_kind"));
        mvc.perform(post("/api/sessions/{id}/interruptions/{interruptionId}/answer", id, "c1")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"text\":\"Berlin\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("wrong_kind"));

        assertThat(openIds(id)).as("both still wait").containsExactly("c1", "q1");
        // A client that attaches while the turn waits learns of both kinds.
        MvcResult late = mvc.perform(get("/api/sessions/{id}/stream", id))
                .andExpect(request().asyncStarted()).andReturn();
        await(late, content -> content.contains("\"type\":\"attached\""));
        assertThat(contentOf(late)).containsSubsequence("\"interruptions\":[{",
                "\"kind\":\"tool_approval\"", "\"callId\":\"c1\"", "\"kind\":\"user_input\"", "\"callId\":\"q1\"");
    }

    @Test
    void a_second_answer_and_one_to_a_call_that_never_asked_find_nothing_open() throws Exception {
        Session session = runtime.sessionService().createSession(SessionSpec.of(OPERATOR));
        String id = session.id().value();
        script.add(TurnMessage.toolCalls(List.of(ToolCall.of("q1", "ask_user", Map.of("question", "Which city?")))));
        MvcResult turn = mvc.perform(post("/api/sessions/{id}/chat", id).contentType(MediaType.APPLICATION_JSON)
                .content("{\"message\":\"Weather?\"}")).andExpect(request().asyncStarted()).andReturn();
        awaitClosed(turn);

        mvc.perform(post("/api/sessions/{id}/interruptions/{interruptionId}/answer", id, "q1")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"text\":\"Berlin\"}"))
                .andExpect(status().isOk());
        mvc.perform(post("/api/sessions/{id}/interruptions/{interruptionId}/answer", id, "q1")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"text\":\"Paris\"}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.turns.length()").value(0))
                .andExpect(jsonPath("$.notDelivered[0].answer.interruptionId").value("q1"))
                .andExpect(jsonPath("$.notDelivered[0].answer.answer.text").value("Paris"))
                .andExpect(jsonPath("$.notDelivered[0].reason").value("not_waiting"));
        mvc.perform(post("/api/sessions/{id}/interruptions/{interruptionId}/answer", id, "never")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"approved\":false,\"text\":\"no\"}"))
                .andExpect(status().isNotFound());
    }

    @Test
    void a_body_that_is_neither_a_decision_nor_a_reply_or_both_is_a_bad_request() throws Exception {
        Session session = runtime.sessionService().createSession(SessionSpec.of(OPERATOR));

        for (String body : List.of("{}", "{\"approved\":true,\"text\":\"Berlin\"}", "{\"note\":\"no\"}", "{\"approved\":false,\"note\":\"no\"}")) {
            mvc.perform(post("/api/sessions/{id}/interruptions/{interruptionId}/answer", session.id().value(), "c1")
                            .contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.error").isNotEmpty());
        }
    }

    @Test
    void a_rejection_carries_its_note_to_the_model() throws Exception {
        Session session = runtime.sessionService().createSession(SessionSpec.of(OPERATOR));
        String id = session.id().value();
        script.add(TurnMessage.toolCalls(List.of(ToolCall.of("c1", "bash", Map.of()))));
        MvcResult stream = mvc.perform(get("/api/sessions/{id}/stream", id))
                .andExpect(request().asyncStarted()).andReturn();
        MvcResult turn = mvc.perform(post("/api/sessions/{id}/chat", id).contentType(MediaType.APPLICATION_JSON)
                .content("{\"message\":\"Run it.\"}")).andExpect(request().asyncStarted()).andReturn();
        awaitClosed(turn);

        mvc.perform(post("/api/sessions/{id}/interruptions/{interruptionId}/answer", id, "c1")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"approved\":false,\"text\":\"Not on Fridays\"}"))
                .andExpect(status().isOk());

        await(stream, content -> content.contains("\"type\":\"done\""));
        assertThat(contentOf(stream)).contains("\"status\":\"rejected\"").contains("Not on Fridays");
    }

    @Test
    void the_approvals_endpoints_are_gone() throws Exception {
        Session session = runtime.sessionService().createSession(SessionSpec.of(OPERATOR));

        assertThat(mvc.perform(get("/api/sessions/{id}/approvals", session.id().value()))
                .andExpect(status().isNotFound()).andReturn().getHandler()).isNull();
        assertThat(mvc.perform(post("/api/sessions/{id}/approvals/{callId}", session.id().value(), "c1")
                .param("approved", "true")).andExpect(status().isNotFound()).andReturn().getHandler()).isNull();
    }

    /** The ids of what the session waits for, as the list answers them. */
    private List<String> openIds(String sessionId) throws Exception {
        String listed = contentOf(mvc.perform(get("/api/sessions/{id}/interruptions", sessionId)).andReturn());
        List<String> ids = new java.util.ArrayList<>();
        new ObjectMapper().readTree(listed).path("data").forEach(open -> ids.add(open.path("call").path("callId").asText()));
        return ids;
    }

    private static void await(java.util.concurrent.Callable<Boolean> reached) throws Exception {
        long deadline = System.currentTimeMillis() + 10_000;
        while (!reached.call() && System.currentTimeMillis() < deadline) {
            Thread.sleep(10);
        }
        assertThat(reached.call()).as("reached").isTrue();
    }

    private static String liveTurnOf(MvcResult attached) throws Exception {
        Matcher live = Pattern.compile("\"liveTurnId\":\"([^\"]+)\"").matcher(contentOf(attached));
        assertThat(live.find()).isTrue();
        return live.group(1);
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
        Matcher seq = Pattern.compile("\"sequence\":(\\d+)").matcher(contentOf(result));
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
