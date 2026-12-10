package ai.mindconnect.agentrest.controller;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agentrest.auth.SessionAccess;
import ai.mindconnect.agentrest.auth.Oversight;
import ai.mindconnect.agentrest.auth.VectorStoreAccess;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agentrest.VectorStoreFixture;
import ai.mindconnect.agentrest.service.VectorStoreRestService;
import ai.mindconnect.vectorstore.domain.StoreScope;
import ai.mindconnect.vectorstore.domain.VectorStoreDefinition;
import ai.mindconnect.vectorstore.domain.VectorStoreTemplate;
import ai.mindconnect.vectorstore.port.in.VectorStoreService;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * A knowledge base is shared; a chat's upload store answers only to the
 * chat's user. Nobody else sees it listed, and every store-addressed endpoint
 * answers 404 before the service is asked — for a registered store and for
 * one that only carries the name. Ingestion hands the caller on, so the
 * service reads only a file the caller may read.
 */
class VectorStoreApiControllerOwnershipTest {

    private static final VectorStoreTemplate TEMPLATE = VectorStoreTemplate.of("default", "embeddings");

    private final TestCallers callers = new TestCallers();
    private final ai.mindconnect.agentrest.SessionFixture sessions = new ai.mindconnect.agentrest.SessionFixture();
    private final VectorStoreRestService service = mock(VectorStoreRestService.class);
    /** Where the chat store is registered, which the access rule reads. */
    private final VectorStoreService stores = VectorStoreFixture.inMemory();

    private String alicesStore;
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        SessionId alicesSession = sessions.open("alice", null).id();
        alicesStore = stores.chatStoreName(alicesSession);

        VectorStoreDefinition chatStore = VectorStoreDefinition.fromTemplate(
                alicesStore, TEMPLATE, StoreScope.session(alicesSession), Optional.empty());
        VectorStoreDefinition knowledgeBase = VectorStoreDefinition.fromTemplate(
                "handbook", TEMPLATE, StoreScope.GLOBAL, Optional.empty());
        stores.saveDefinition(chatStore);
        stores.saveDefinition(knowledgeBase);
        when(service.definitions()).thenReturn(List.of(chatStore, knowledgeBase));
        when(service.definition(alicesStore)).thenReturn(Optional.of(chatStore));
        when(service.definition("handbook")).thenReturn(Optional.of(knowledgeBase));

        StaticListableBeanFactory beans = new StaticListableBeanFactory();
        beans.addBean("vectorStoreService", stores);
        VectorStoreApiController controller = new VectorStoreApiController(service, new VectorStoreAccess(
                new SessionAccess(sessions.runtime(), new Oversight(sessions.runtime(), false)),
                beans.getBeanProvider(VectorStoreService.class), new Oversight(sessions.runtime(), false)));
        mvc = MockMvcBuilders.standaloneSetup(controller).setCustomArgumentResolvers(callers.resolver()).build();
    }

    @Test
    void theListHoldsTheKnowledgeBasesAndOnlyTheCallersOwnChatStores() throws Exception {
        callers.actAs("alice");
        mvc.perform(get("/api/vector-stores/stores"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2));

        callers.actAs("bob");
        mvc.perform(get("/api/vector-stores/stores"))
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].name").value("handbook"));
    }

    @Test
    void someoneElsesChatStoreIsNotFoundAndTheServiceIsNeverAsked() throws Exception {
        callers.actAs("bob");

        mvc.perform(get("/api/vector-stores/stores/{name}", alicesStore)).andExpect(status().isNotFound());
        mvc.perform(json(post("/api/vector-stores/stores/{name}/search", alicesStore), "{\"query\":\"salary\"}"))
                .andExpect(status().isNotFound());
        mvc.perform(json(put("/api/vector-stores/stores/{name}/documents/{id}", alicesStore, "notes"),
                "{\"chunks\":[{\"text\":\"planted\"}]}"))
                .andExpect(status().isNotFound());
        mvc.perform(json(post("/api/vector-stores/stores/{name}/ingest", alicesStore), "{\"fileId\":\"file-1\"}"))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/vector-stores/stores/{name}/entries", alicesStore)).andExpect(status().isNotFound());
        mvc.perform(delete("/api/vector-stores/stores/{name}", alicesStore)).andExpect(status().isNotFound());

        verify(service, never()).search(any(), any(), anyInt(), anyDouble(), any(), any());
        verify(service, never()).upsertDocument(any(), any(), any());
        verify(service, never()).entries(any());
        verify(service, never()).ingestStoredFile(any(), any(), any());
        verify(service, never()).deleteStore(any());
    }

    @Test
    void theChatsUserReachesTheirStoreAndEveryoneReachesAKnowledgeBase() throws Exception {
        when(service.search(any(), any(), anyInt(), anyDouble(), any(), any())).thenReturn(List.of());

        callers.actAs("alice");
        mvc.perform(get("/api/vector-stores/stores/{name}", alicesStore)).andExpect(status().isOk());
        mvc.perform(json(post("/api/vector-stores/stores/{name}/search", alicesStore), "{\"query\":\"notes\"}"))
                .andExpect(status().isOk());

        callers.actAs("bob");
        mvc.perform(json(post("/api/vector-stores/stores/{name}/search", "handbook"), "{\"query\":\"notes\"}"))
                .andExpect(status().isOk());
    }

    @Test
    void aChatStoreNameIsTheChatsUsersEvenBeforeTheStoreIsRegistered() throws Exception {
        when(service.search(any(), any(), anyInt(), anyDouble(), any(), any())).thenReturn(List.of());
        String unregistered = stores.chatStoreName(sessions.open("alice", null).id());

        callers.actAs("bob");
        mvc.perform(json(put("/api/vector-stores/stores/{name}/documents/{id}", unregistered, "notes"),
                "{\"chunks\":[{\"text\":\"planted\"}]}"))
                .andExpect(status().isNotFound());
        mvc.perform(json(post("/api/vector-stores/stores/{name}/search", "session-no-such-chat"), "{\"query\":\"x\"}"))
                .andExpect(status().isNotFound());

        callers.actAs("alice");
        mvc.perform(json(post("/api/vector-stores/stores/{name}/search", unregistered), "{\"query\":\"x\"}"))
                .andExpect(status().isOk());
    }

    @Test
    void noStoreIsCreatedUnderAChatStoreName() throws Exception {
        callers.actAs("alice");

        mvc.perform(json(post("/api/vector-stores/stores"), "{\"name\":\"session-anything\"}"))
                .andExpect(status().isBadRequest());

        verify(service, never()).createStore(any(), any());
    }

    @Test
    void ingestionReadsTheFileAsTheCaller() throws Exception {
        when(service.ingestStoredFile(any(), any(), any())).thenReturn("ingested");

        callers.actAs("bob");
        mvc.perform(json(post("/api/vector-stores/stores/{name}/ingest", "handbook"), "{\"fileId\":\"file-1\"}"))
                .andExpect(status().isOk());

        verify(service).ingestStoredFile("handbook", "file-1", UserId.of("bob"));
    }

    private static org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder json(
            org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder request, String body) {
        return request.contentType(MediaType.APPLICATION_JSON).content(body);
    }
}
