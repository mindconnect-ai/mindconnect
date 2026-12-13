package ai.mindconnect.agent.api.rest.controller;

import ai.mindconnect.agent.api.rest.config.HostJson;
import ai.mindconnect.agent.api.service.SessionFileService;
import ai.mindconnect.agent.api.rest.auth.RequestRefusedAdvice;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.api.service.SessionFixture;
import ai.mindconnect.agent.api.service.SessionStarter;
import ai.mindconnect.agent.management.port.in.ManagedSessionHandle;
import ai.mindconnect.agent.management.port.in.ScopedManagement;
import ai.mindconnect.agent.api.rest.service.TurnFrameStream;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.plugin.memory.MemoryCompaction;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.jackson.IdJsonModule;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.api.service.auth.SessionAccess;
import ai.mindconnect.agent.api.service.auth.Oversight;
import ai.mindconnect.filestore.adapter.file.FilesystemFileStore;
import ai.mindconnect.jackson.JsonMapperFactory;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import ai.mindconnect.agent.session.port.in.TurnListener;

/**
 * Sessions are the caller's: opened for the caller, listed for the caller, and
 * every session-addressed endpoint answers someone else's session exactly like
 * a missing one — before anything reaches the chat service.
 */
class SessionApiControllerOwnershipTest {

    @TempDir
    Path dir;

    private final TestCallers callers = new TestCallers();
    private static final String AGENT = "a1";

    private final SessionFixture sessions = new SessionFixture();
    /** No turn runs in these tests: what reaches the services behind the controller is all that is looked at. */
    private final ManagedSessionHandle session = org.mockito.Mockito.mock(ManagedSessionHandle.class);
    /** Where the controller and session access open a session as a handle. */
    private final ScopedManagement scopedManagement = sessions.scoped();
    private final TurnFrameStream frameStream =
            org.mockito.Mockito.mock(TurnFrameStream.class);
    private final ai.mindconnect.agent.management.port.in.SessionManagement management = sessions.management();
    private final MemoryCompaction compaction =
            org.mockito.Mockito.mock(MemoryCompaction.class);
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = mvcWith(new Oversight(sessions.runtime()));
    }

    private MockMvc mvcWith(Oversight oversight) {
        SessionStarter opener =
                org.mockito.Mockito.mock(SessionStarter.class);
        org.mockito.Mockito.when(opener.startSession(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any(),
                        org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any(),
                        org.mockito.ArgumentMatchers.any()))
                .thenAnswer(call -> sessions.openOn(call.<ai.mindconnect.agent.AgentId>getArgument(0).value(),
                        call.<UserId>getArgument(1).value()));
        sessions.registry().provide(MemoryCompaction.class, () -> compaction);
        org.mockito.Mockito.when(scopedManagement.openExistingSession(org.mockito.ArgumentMatchers.any()))
                .thenReturn(java.util.Optional.of(session));
        SessionApiController controller = new SessionApiController(scopedManagement, frameStream, sessions.registry(),
                opener, files(sessions.registry()), new SessionAccess(sessions.runtime(), oversight), HostJson.MAPPER);
        return MockMvcBuilders.standaloneSetup(controller).setCustomArgumentResolvers(callers.resolver())
                .setMessageConverters(HostJson.converters())
                .setControllerAdvice(new RequestRefusedAdvice()).build();
    }

    /** Carol administers the namespace; nobody else does. */
    private MockMvc mvcWhereCarolOversees() {
        return mvcWith(new Oversight(sessions.runtime()) {
            @Override
            public boolean overseesOthers(UserId caller) {
                return UserId.of("carol").equals(caller);
            }

            /** carol as the default rules have an overseer: she reads and deletes, and writes nothing of others. */
            @Override
            public boolean allows(UserId caller, ai.mindconnect.agent.access.domain.AccessAction action,
                                  ai.mindconnect.agent.access.domain.AccessResource what) {
                return UserId.of("carol").equals(caller) && (action == ai.mindconnect.agent.access.domain.AccessAction.DELETE
                        || action == ai.mindconnect.agent.access.domain.AccessAction.READ)
                        || super.allows(caller, action, what);
            }
        });
    }

    private List<ai.mindconnect.agent.management.domain.ManagedSession> sessionsOf(String user) {
        return management.getSessions(UserId.of(user));
    }

    @Test
    void aSessionStartsForTheCallerWhateverTheBodySays() throws Exception {
        callers.actAs("alice");

        mvc.perform(post("/api/sessions").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"agentId\":\"" + AGENT + "\",\"userId\":\"mallory\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.userId").value("alice"));

        assertThat(sessionsOf("alice")).hasSize(1);
        assertThat(sessionsOf("mallory")).isEmpty();
    }

    @Test
    void theSessionListHoldsOnlyTheCallersSessions() throws Exception {
        String alices = sessions.openOn(AGENT, "alice").id().value();
        sessions.openOn(AGENT, "bob");
        callers.actAs("alice");

        // A userId parameter from an older client changes nothing.
        mvc.perform(get("/api/sessions").param("agentId", AGENT).param("userId", "bob"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(alices));
    }

    @Test
    void allSessionsAreTheNamespacesForAnAdminAndTheCallersOwnForAnyoneElse() throws Exception {
        String alices = sessions.openOn(AGENT, "alice").id().value();
        String bobs = sessions.openOn(AGENT, "bob").id().value();
        MockMvc overseen = mvcWhereCarolOversees();

        callers.actAs("carol");
        overseen.perform(get("/api/sessions").param("agentId", AGENT).param("all", "true"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[*].id", org.hamcrest.Matchers.containsInAnyOrder(alices, bobs)));
        overseen.perform(get("/api/sessions").param("agentId", AGENT))
                .andExpect(jsonPath("$.length()").value(0)); // without all, an admin lists their own

        callers.actAs("alice");
        overseen.perform(get("/api/sessions").param("agentId", AGENT).param("all", "true"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(alices));
    }

    @Test
    void anOverseerReadsAndDeletesSomebodyElsesSessionButDoesNotWriteIt_anyoneElseFindsNone() throws Exception {
        String alices = sessions.openOn(AGENT, "alice").id().value();
        MockMvc overseen = mvcWhereCarolOversees();

        callers.actAs("bob");
        overseen.perform(get("/api/sessions/{id}", alices)).andExpect(status().isNotFound());

        callers.actAs("carol");
        overseen.perform(get("/api/sessions/{id}", alices))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.userId").value("alice"));
        overseen.perform(get("/api/sessions/{id}/history", alices)).andExpect(status().isOk());
        overseen.perform(delete("/api/sessions/{id}/chat", alices)).andExpect(status().isForbidden());
        overseen.perform(post("/api/sessions/{id}/compress", alices)).andExpect(status().isForbidden());
        overseen.perform(delete("/api/sessions/{id}", alices)).andExpect(status().isNoContent());
        assertThat(sessionsOf("alice")).isEmpty();
    }

    @Test
    void someoneElsesSessionIsNotFoundOnEveryEndpoint() throws Exception {
        String bobs = sessions.openOn(AGENT, "bob").id().value();
        callers.actAs("alice");

        for (MockHttpServletRequestBuilder request : sessionEndpoints(bobs)) {
            mvc.perform(request).andExpect(status().isNotFound());
        }

        org.mockito.Mockito.verify(scopedManagement, org.mockito.Mockito.never())
                .openExistingSession(org.mockito.ArgumentMatchers.any());
        org.mockito.Mockito.verifyNoInteractions(session, frameStream, compaction);
        // Asked whose session it is, and nothing else.
        org.mockito.Mockito.verify(management, org.mockito.Mockito.atLeastOnce())
                .findSession(org.mockito.ArgumentMatchers.any());
        org.mockito.Mockito.verifyNoMoreInteractions(management);
        assertThat(sessionsOf("bob")).as("the session was not deleted").hasSize(1);
    }

    @Test
    void aMissingSessionAnswersTheSame() throws Exception {
        callers.actAs("alice");

        for (MockHttpServletRequestBuilder request : sessionEndpoints(SessionId.random().value())) {
            mvc.perform(request).andExpect(status().isNotFound());
        }
    }

    @Test
    void theOwnerReachesTheirSession() throws Exception {
        String alices = sessions.openOn(AGENT, "alice").id().value();
        callers.actAs("alice");

        mvc.perform(get("/api/sessions/{id}/history", alices))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").isEmpty());
        mvc.perform(get("/api/sessions/{id}/interruptions", alices)).andExpect(status().isOk());
        mvc.perform(post("/api/sessions/{id}/compress", alices))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.compressedMessages").value(0));
        mvc.perform(delete("/api/sessions/{id}", alices)).andExpect(status().isNoContent());

        org.mockito.Mockito.verify(scopedManagement, org.mockito.Mockito.atLeastOnce()).openExistingSession(SessionId.of(alices));
        org.mockito.Mockito.verify(session).getOpenInterruptions();
        org.mockito.Mockito.verify(compaction).compact(SessionId.of(alices));
        assertThat(sessionsOf("alice")).isEmpty();
    }

    @Test
    void theHistoryGivesEachMessageItsPlaceAndTheMessageAsTheTurnWroteIt() throws Exception {
        String alices = sessions.openOn(AGENT, "alice").id().value();
        sessions.store().append(SessionId.of(alices), List.of(
                ai.mindconnect.agent.loop.domain.TurnMessage.user(List.of(
                        new ai.mindconnect.agent.loop.domain.ContentPart.Text("What time is it?"))).inTurn(TurnId.of("t1")),
                ai.mindconnect.agent.loop.domain.TurnMessage.toolCalls(List.of(
                        ai.mindconnect.agent.loop.domain.ToolCall.of("call_1", "clock", java.util.Map.of())))
                        .inTurn(TurnId.of("t1"))));
        callers.actAs("alice");

        mvc.perform(get("/api/sessions/{id}/history", alices))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].sequence").value(1))
                .andExpect(jsonPath("$[0].message.type").value("USER"))
                .andExpect(jsonPath("$[0].message.turnId").value("t1"))
                .andExpect(jsonPath("$[0].message.content[0].kind").value("text"))
                .andExpect(jsonPath("$[0].message.content[0].text").value("What time is it?"))
                .andExpect(jsonPath("$[1].message.type").value("TOOL_CALL"))
                .andExpect(jsonPath("$[1].message.toolCalls[0].callId").value("call_1"))
                .andExpect(jsonPath("$[1].message.toolCalls[0].toolName").value("clock"));
        mvc.perform(delete("/api/sessions/{id}/messages", alices).param("fromSeq", "2").param("toSeq", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.deletedMessages").value(1));
        assertThat(management.getMessages(SessionId.of(alices))).hasSize(1);
    }

    @Test
    void a_message_a_guard_refuses_is_a_bad_request_with_the_reason() throws Exception {
        String alices = sessions.openOn(AGENT, "alice").id().value();
        callers.actAs("alice");
        org.mockito.Mockito.when(session.submit(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any()))
                .thenThrow(new ai.mindconnect.agent.session.domain.TurnRefusedException("no account numbers"));
        // The stream sets the turn going with its listener, as the real one does.
        org.mockito.Mockito.when(frameStream.stream(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any()))
                .thenAnswer(call -> {
                    call.<java.util.function.Consumer<TurnListener>>getArgument(0).accept(TurnListener.NOBODY);
                    return null;
                });

        mvc.perform(post("/api/sessions/{id}/chat", alices).contentType(MediaType.TEXT_PLAIN).content("IBAN DE00"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("The turn was refused: no account numbers"));
    }

    @Test
    void theUserStreamIsTheCallersOnly() throws Exception {
        callers.actAs("alice");

        mvc.perform(get("/api/users/bob/stream")).andExpect(status().isNotFound());
        mvc.perform(get("/api/users/me/stream")).andExpect(request().asyncStarted());
        mvc.perform(get("/api/users/alice/stream")).andExpect(request().asyncStarted());
    }

    /** One request for every endpoint under {@code /api/sessions/{sessionId}}. */
    private static List<MockHttpServletRequestBuilder> sessionEndpoints(String sessionId) {
        return List.of(
                post("/api/sessions/{id}/chat", sessionId).contentType(MediaType.TEXT_PLAIN).content("Hello"),
                post("/api/sessions/{id}/chat", sessionId).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"message\":\"Hello\"}"),
                delete("/api/sessions/{id}/chat", sessionId),
                get("/api/sessions/{id}/stream", sessionId),
                get("/api/sessions/{id}/history", sessionId),
                delete("/api/sessions/{id}/messages", sessionId).param("fromSeq", "1").param("toSeq", "2"),
                get("/api/sessions/{id}/memory", sessionId),
                post("/api/sessions/{id}/compress", sessionId),
                get("/api/sessions/{id}/interruptions", sessionId),
                post("/api/sessions/{id}/interruptions/{interruptionId}/answer", sessionId, "call-1")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"approved\":true}"),
                delete("/api/sessions/{id}", sessionId));
    }

    private SessionFileService files(ai.mindconnect.plugin.PluginRegistry registry) {
        return new SessionFileService(new FilesystemFileStore(dir, ScopeSupplier.fixed(new Namespace("test")),
                new JsonMapperFactory(List.of(new IdJsonModule()))), java.util.Optional::empty,
                java.util.Optional::empty, registry, new ai.mindconnect.agent.api.service.IngestionWorkflowExecution(java.util.Optional::empty,         java.util.Optional::empty, registry), dir.toString(),
                java.util.Optional::empty, java.util.Optional::empty);
    }

    @Test
    void a_session_forks_as_its_child_for_its_owner_alone() throws Exception {
        SessionId alices = sessions.openOn(AGENT, "alice").id();
        callers.actAs("alice");
        String child = com.jayway.jsonpath.JsonPath.read(
                mvc.perform(post("/api/sessions/" + alices.value() + "/fork-as-child"))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.userId").value("alice"))
                        .andReturn().getResponse().getContentAsString(), "$.id");
        assertThat(management.getChildSessions(alices)).extracting(session -> session.id().value())
                .containsExactly(child);

        callers.actAs("mallory");
        mvc.perform(post("/api/sessions/" + alices.value() + "/fork-as-child")).andExpect(status().isNotFound());
        assertThat(sessionsOf("mallory")).isEmpty();
    }
}
