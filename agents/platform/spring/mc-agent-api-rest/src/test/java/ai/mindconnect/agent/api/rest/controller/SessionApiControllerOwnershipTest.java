package ai.mindconnect.agent.api.rest.controller;

import ai.mindconnect.filestore.port.out.FileStore;

import static ai.mindconnect.agent.api.rest.controller.ApiRuntime.ALICE;
import static ai.mindconnect.agent.api.rest.controller.ApiRuntime.BOB;
import static ai.mindconnect.agent.api.rest.controller.ApiRuntime.CAROL;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

import org.hamcrest.Matchers;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.api.rest.auth.RequestRefusedAdvice;
import ai.mindconnect.agent.api.rest.config.HostJson;
import ai.mindconnect.agent.api.service.SessionFixture;
import ai.mindconnect.agent.loop.domain.ContentPart;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.port.in.ManagedSessionHandle;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.session.domain.TurnRefusedException;
import ai.mindconnect.agent.session.port.in.TurnListener;
import ai.mindconnect.agent.session.port.in.TurnService;

/**
 * Sessions over REST on a runtime with the access plugin, two users and an administrator: a session starts and
 * lists for the caller, every session endpoint answers another user's session exactly like a missing one, and
 * the administrator reads and deletes a user's session but writes nothing of it. The history and a refused
 * message are looked at over a session fixture.
 */
class SessionApiControllerOwnershipTest {

    @TempDir
    Path dir;

    private ApiRuntime api;
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        api = new ApiRuntime(dir);
        mvc = api.mvc(api.sessionController(), api.runningTurnController(), api.directoryController());
    }

    @AfterEach
    void tearDown() {
        api.close();
    }

    private List<ManagedSession> sessionsOf(UserId user) {
        return api.runtime.in(Scope.system(ApiRuntime.ACME)).sessionManagement().getSessions(user);
    }

    @Test
    void aSessionStartsForTheCallerAndABodyNamingAnotherUserIsRefused() throws Exception {
        api.actAs(ALICE);

        mvc.perform(post("/api/sessions").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"agentId\":\"" + api.helper.id().value() + "\",\"userId\":\"" + BOB.value() + "\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("invalid"))
                .andExpect(jsonPath("$.error").value(org.hamcrest.Matchers.startsWith("Unknown key \"userId\"")));
        mvc.perform(post("/api/sessions").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"agentId\":\"" + api.helper.id().value() + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.userId").value(ALICE.value()));

        assertThat(sessionsOf(ALICE)).hasSize(1);
        assertThat(sessionsOf(BOB)).isEmpty();
    }

    @Test
    void theSessionsUnderASessionAreListedForItsOwnerOnly() throws Exception {
        String alices = api.sessionOf(ALICE).id().value();
        api.actAs(ALICE);
        mvc.perform(get("/api/sessions/{id}/children", alices)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(0));

        mvc.perform(post("/api/sessions/{id}/fork-as-child", alices)).andExpect(status().isOk());

        mvc.perform(get("/api/sessions/{id}/children", alices))
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].parentId").value(alices));
        api.actAs(BOB);
        mvc.perform(get("/api/sessions/{id}/children", alices)).andExpect(status().isNotFound());
    }

    @Test
    void nobodySignedInIsRefusedBeforeAnythingHappens() throws Exception {
        api.actAs(null);

        mvc.perform(get("/api/sessions").param("agentId", api.helper.id().value()))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/api/sessions").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"agentId\":\"" + api.helper.id().value() + "\"}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void theSessionListHoldsTheCallersSessions_allOfThemForTheAdministrator() throws Exception {
        String alices = api.sessionOf(ALICE).id().value();
        String bobs = api.sessionOf(BOB).id().value();
        String agent = api.helper.id().value();

        api.actAs(ALICE);
        mvc.perform(get("/api/sessions").param("agentId", agent).param("userId", BOB.value()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[*].id", Matchers.contains(alices)));
        mvc.perform(get("/api/sessions").param("agentId", agent).param("all", "true"))
                .andExpect(jsonPath("$.data[*].id", Matchers.contains(alices)));

        api.actAs(CAROL);
        mvc.perform(get("/api/sessions").param("agentId", agent).param("all", "true"))
                .andExpect(jsonPath("$.data[*].id", Matchers.containsInAnyOrder(alices, bobs)));
        mvc.perform(get("/api/sessions").param("agentId", agent))
                .andExpect(jsonPath("$.data.length()").value(0));
    }

    @Test
    void withoutAnAgentTheSessionListHoldsTheCallersSessionsOnEveryAgent() throws Exception {
        ManagedAgent other = api.runtime.in(Scope.of(ApiRuntime.ACME, CAROL)).agentManagement().create(ManagedAgent.of(
                AgentDefinition.of("other", "any").withDescription("Another agent.").withInstructions("Work.")));
        String onHelper = api.sessionOf(ALICE).id().value();
        String onOther = api.sessionOf(ALICE, other).id().value();
        api.sessionOf(BOB);

        api.actAs(ALICE);
        mvc.perform(get("/api/sessions"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[*].id", Matchers.containsInAnyOrder(onHelper, onOther)));
        mvc.perform(get("/api/sessions").param("all", "true"))
                .andExpect(jsonPath("$.data[*].id", Matchers.containsInAnyOrder(onHelper, onOther)));
    }

    @Test
    void anotherUsersSessionIsNotFoundOnEveryEndpointAndStaysAsItWas() throws Exception {
        String alices = api.sessionOf(ALICE).id().value();
        api.actAs(BOB);

        for (MockHttpServletRequestBuilder request : sessionEndpoints(alices)) {
            mvc.perform(request).andExpect(status().isNotFound());
        }
        mvc.perform(post("/api/sessions/{id}/fork-as-child", alices)).andExpect(status().isNotFound());

        assertThat(sessionsOf(ALICE)).hasSize(1);
        assertThat(sessionsOf(BOB)).isEmpty();
    }

    @Test
    void aMissingSessionAnswersTheSame() throws Exception {
        api.actAs(ALICE);

        for (MockHttpServletRequestBuilder request : sessionEndpoints(SessionId.random().value())) {
            mvc.perform(request).andExpect(status().isNotFound());
        }
    }

    @Test
    void theAdministratorReadsAndDeletesAUsersSessionButWritesNothingOfIt() throws Exception {
        String alices = api.sessionOf(ALICE).id().value();
        api.actAs(CAROL);

        mvc.perform(get("/api/sessions/{id}", alices))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.userId").value(ALICE.value()));
        mvc.perform(get("/api/sessions/{id}/messages", alices)).andExpect(status().isOk());
        mvc.perform(post("/api/sessions/{id}/compress", alices)).andExpect(status().isForbidden());
        mvc.perform(post("/api/sessions/{id}/fork-as-child", alices)).andExpect(status().isForbidden());
        mvc.perform(post("/api/sessions/{id}/chat", alices).contentType(MediaType.APPLICATION_JSON).content("{\"message\":\"Hello\"}"))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/sessions/{id}/steer", alices).contentType(MediaType.APPLICATION_JSON).content("{\"message\":\"Stop.\"}"))
                .andExpect(status().isForbidden());
        mvc.perform(delete("/api/sessions/{id}", alices)).andExpect(status().isNoContent());

        assertThat(sessionsOf(ALICE)).isEmpty();
    }

    @Test
    void theOwnerReachesTheirSessionAndForksIt() throws Exception {
        String alices = api.sessionOf(ALICE).id().value();
        api.actAs(ALICE);

        mvc.perform(get("/api/sessions/{id}/messages", alices))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").isEmpty());
        mvc.perform(get("/api/sessions/{id}/interruptions", alices)).andExpect(status().isOk());
        mvc.perform(get("/api/sessions/{id}/waiting-messages", alices)).andExpect(status().isOk());
        mvc.perform(post("/api/sessions/{id}/fork-as-child", alices))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.userId").value(ALICE.value()));
        mvc.perform(delete("/api/sessions/{id}", alices)).andExpect(status().isNoContent());

        assertThat(sessionsOf(ALICE)).extracting(ManagedSession::id).doesNotContain(SessionId.of(alices));
    }

    @Test
    void theUserStreamIsTheCallersOnly() throws Exception {
        api.actAs(ALICE);

        mvc.perform(get("/api/users/{user}/stream", BOB.value())).andExpect(status().isNotFound());
        mvc.perform(get("/api/users/me/stream")).andExpect(request().asyncStarted());
        mvc.perform(get("/api/users/{user}/stream", ALICE.value())).andExpect(request().asyncStarted());
    }

    @Test
    void theHistoryGivesEachMessageItsPlaceAndTheMessageAsTheTurnWroteIt() throws Exception {
        SessionFixture sessions = new SessionFixture();
        String alices = sessions.openOn("a1", "alice").id().value();
        sessions.store().append(SessionId.of(alices), List.of(
                TurnMessage.user(List.of(new ContentPart.Text("What time is it?"))).inTurn(TurnId.of("t1")),
                TurnMessage.toolCalls(List.of(ToolCall.of("call_1", "clock", java.util.Map.of())))
                        .inTurn(TurnId.of("t1"))));
        MockMvc fixture = overTheFixture(sessions);

        fixture.perform(get("/api/sessions/{id}/messages", alices))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].sequence").value(1))
                .andExpect(jsonPath("$.data[0].message.type").value("user"))
                .andExpect(jsonPath("$.data[0].message.turnId").value("t1"))
                .andExpect(jsonPath("$.data[0].message.content[0].kind").value("text"))
                .andExpect(jsonPath("$.data[0].message.content[0].text").value("What time is it?"))
                .andExpect(jsonPath("$.data[1].message.type").value("tool_call"))
                .andExpect(jsonPath("$.data[1].message.toolCalls[0].callId").value("call_1"))
                .andExpect(jsonPath("$.data[1].message.toolCalls[0].toolName").value("clock"));
        fixture.perform(delete("/api/sessions/{id}/messages", alices).param("fromSequence", "2").param("toSequence", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.deletedMessages").value(1));
        assertThat(sessions.management().getMessages(SessionId.of(alices))).hasSize(1);
    }

    @Test
    void a_message_a_guard_refuses_is_a_bad_request_with_the_reason() throws Exception {
        SessionFixture sessions = new SessionFixture();
        String alices = sessions.openOn("a1", "alice").id().value();
        ManagedSessionHandle session = org.mockito.Mockito.mock(ManagedSessionHandle.class);
        org.mockito.Mockito.when(sessions.runtime().openExistingSession(org.mockito.ArgumentMatchers.any()))
                .thenReturn(Optional.of(session));
        org.mockito.Mockito.when(session.submit(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any()))
                .thenThrow(new TurnRefusedException("no account numbers"));
        TurnFrameStream frameStream = org.mockito.Mockito.mock(TurnFrameStream.class);
        org.mockito.Mockito.when(frameStream.stream(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any(),
                        org.mockito.ArgumentMatchers.any()))
                .thenAnswer(call -> {
                    call.<java.util.function.Consumer<TurnListener>>getArgument(1).accept(TurnListener.NOBODY);
                    return null;
                });
        withoutFileStore(sessions);
        MockMvc fixture = MockMvcBuilders.standaloneSetup(new SessionApiController(sessions.runtime(),
                        new SessionSse(sessions.runtime(), frameStream, org.mockito.Mockito.mock(ai.mindconnect.agent.api.service.task.UserTaskService.class), HostJson.MAPPER)))
                .setMessageConverters(HostJson.converters())
                .setControllerAdvice(new RequestRefusedAdvice(), new ApiErrorAdvice()).build();

        fixture.perform(post("/api/sessions/{id}/chat", alices).contentType(MediaType.APPLICATION_JSON).content("{\"message\":\"IBAN DE00\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("The turn was refused: no account numbers"));
    }

    private MockMvc overTheFixture(SessionFixture sessions) {
        org.mockito.Mockito.when(sessions.runtime().turnService()).thenReturn(org.mockito.Mockito.mock(TurnService.class));
        withoutFileStore(sessions);
        return MockMvcBuilders.standaloneSetup(new SessionApiController(sessions.runtime(),
                        new SessionSse(sessions.runtime(), org.mockito.Mockito.mock(TurnFrameStream.class), org.mockito.Mockito.mock(ai.mindconnect.agent.api.service.task.UserTaskService.class), HostJson.MAPPER)))
                .setMessageConverters(HostJson.converters())
                .setControllerAdvice(new RequestRefusedAdvice(), new ApiErrorAdvice()).build();
    }

    /** The fixture's runtime has no file store: no endpoint here stores a file. */
    private static void withoutFileStore(SessionFixture sessions) {
        org.mockito.Mockito.doReturn(null).when(sessions.runtime()).get(FileStore.class);
    }

    /** One request for every endpoint under {@code /api/sessions/{sessionId}} that names the session. */
    private static List<MockHttpServletRequestBuilder> sessionEndpoints(String sessionId) {
        return List.of(
                get("/api/sessions/{id}", sessionId),
                post("/api/sessions/{id}/chat", sessionId).contentType(MediaType.APPLICATION_JSON).content("{\"message\":\"Hello\"}"),
                post("/api/sessions/{id}/chat", sessionId).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"message\":\"Hello\"}"),
                post("/api/sessions/{id}/cancel", sessionId),
                get("/api/sessions/{id}/stream", sessionId),
                get("/api/sessions/{id}/messages", sessionId),
                delete("/api/sessions/{id}/messages", sessionId).param("fromSequence", "1").param("toSequence", "2"),
                get("/api/sessions/{id}/working-memory", sessionId),
                post("/api/sessions/{id}/compress", sessionId),
                get("/api/sessions/{id}/interruptions", sessionId),
                post("/api/sessions/{id}/interruptions/{interruptionId}/answer", sessionId, "call-1")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"approved\":true}"),
                post("/api/sessions/{id}/steer", sessionId).contentType(MediaType.APPLICATION_JSON).content("{\"message\":\"Stop.\"}"),
                get("/api/sessions/{id}/waiting-messages", sessionId),
                delete("/api/sessions/{id}/waiting-messages/{message}", sessionId, "m1"),
                put("/api/sessions/{id}/directories", sessionId).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"workingDirectory\":null}"),
                delete("/api/sessions/{id}", sessionId));
    }
}
