package ai.mindconnect.agent.api.rest.controller;

import static ai.mindconnect.agent.api.rest.controller.ApiRuntime.ALICE;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;

import org.hamcrest.Matchers;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;

import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.management.attachment.SessionAttachmentService.Indexing;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.filestore.domain.StoredFile;

/**
 * Whether an attached document goes into the session's search index is the caller's choice, {@code indexing}; without
 * one the session's agent decides, and an agent that says nothing leaves it unindexed. This runtime has no workflow engine for the chat store's ingestion: a document asked into
 * the index is still attached, and the answer says why it is not in the index.
 */
class SessionFileApiControllerIndexingTest {

    @TempDir
    Path dir;

    private ApiRuntime api;
    private MockMvc mvc;
    private String session;

    @BeforeEach
    void setUp() {
        api = new ApiRuntime(dir);
        mvc = api.mvc(api.sessionFileController());
        session = api.sessionOf(ALICE).id().value();
        api.actAs(ALICE);
    }

    @AfterEach
    void tearDown() {
        api.close();
    }

    @Test
    void an_upload_without_indexing_is_attached_and_not_indexed() throws Exception {
        mvc.perform(multipart("/api/sessions/{id}/attachments", session).file(notes("notes.txt")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").doesNotExist()).andExpect(jsonPath("$.file.mediaType").value("text/plain"))
                .andExpect(jsonPath("$.store").value(Matchers.nullValue()))
                .andExpect(jsonPath("$.message").value("notes.txt attached — the agent can read it."));

        mvc.perform(get("/api/sessions/{id}/attachments", session))
                .andExpect(jsonPath("$.data[0].name").value("notes.txt"))
                .andExpect(jsonPath("$.data[0].indexed").value(false))
                .andExpect(jsonPath("$.data[0].chunks").value(0));
    }

    @Test
    void an_upload_into_the_search_index_that_cannot_be_indexed_stays_attached_and_says_why() throws Exception {
        mvc.perform(multipart("/api/sessions/{id}/attachments", session).file(notes("notes.txt"))
                        .param("indexing", "search_index"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").doesNotExist()).andExpect(jsonPath("$.file.mediaType").value("text/plain"))
                .andExpect(jsonPath("$.store").value(Matchers.nullValue()))
                .andExpect(jsonPath("$.message").value("notes.txt attached — the agent can read it, but it is not "
                        + "in the search index: the workflow engine is not configured in this application."));

        mvc.perform(get("/api/sessions/{id}/attachments", session))
                .andExpect(jsonPath("$.data[0].indexed").value(false));
    }

    @Test
    void a_stored_file_is_attached_with_the_indexing_its_body_names() throws Exception {
        StoredFile stored = api.as(ALICE, () -> FileApiControllerOwnershipTest.saved(api.fileStore(), "a.txt",
                ALICE.value()));

        mvc.perform(post("/api/sessions/{id}/attachments", session).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fileId\":\"" + stored.id().value() + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("a.txt attached — the agent can read it."));
        mvc.perform(post("/api/sessions/{id}/attachments", session).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fileId\":\"" + stored.id().value() + "\",\"indexing\":\"search_index\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value(Matchers.containsString("not in the search index")));
    }

    @Test
    void without_indexing_an_agent_set_to_index_uploads_decides_and_an_explicit_none_wins() throws Exception {
        AgentDefinition definition = AgentDefinition.of("indexer", "any").withDescription("Indexes.")
                .withInstructions("Work.");
        ManagedAgent indexer = api.runtime.in(Scope.of(ApiRuntime.ACME, ApiRuntime.CAROL)).agentManagement()
                .create(ManagedAgent.of(definition.withMetadata(Indexing.SEARCH_INDEX.writeTo(definition.metadata()))));
        String indexersSession = api.sessionOf(ALICE, indexer).id().value();

        mvc.perform(multipart("/api/sessions/{id}/attachments", indexersSession).file(notes("asked.txt")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value(Matchers.containsString("not in the search index")));
        mvc.perform(multipart("/api/sessions/{id}/attachments", indexersSession).file(notes("plain.txt"))
                        .param("indexing", "none"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("plain.txt attached — the agent can read it."));
    }

    @Test
    void an_unknown_indexing_or_one_in_upper_case_is_a_bad_request_naming_the_values_there_are() throws Exception {
        for (String indexing : new String[] {"everywhere", "SEARCH_INDEX"}) {
            mvc.perform(multipart("/api/sessions/{id}/attachments", session).file(notes("notes.txt"))
                            .param("indexing", indexing))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("invalid"))
                    .andExpect(jsonPath("$.error").value(Matchers.containsString("[as_agent, none, search_index]")));
        }
    }

    private static MockMultipartFile notes(String name) {
        return new MockMultipartFile("file", name, "text/plain", "Pay by Friday.".getBytes(StandardCharsets.UTF_8));
    }
}
