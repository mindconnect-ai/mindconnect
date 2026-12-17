package ai.mindconnect.agent.api.rest.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.hamcrest.Matchers;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessDeniedException;
import ai.mindconnect.agent.access.domain.AccessPrincipal;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.port.in.AccessGuard;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.namespace.access.check.ReadCheckedWorkflowRepository;
import ai.mindconnect.workflow.admin.api.WorkflowApiController;
import ai.mindconnect.workflow.admin.run.RunCheck;
import ai.mindconnect.workflow.admin.service.WorkflowAdminService;
import ai.mindconnect.workflow.domain.WorkflowData;
import ai.mindconnect.workflow.persistence.memory.InMemoryWorkflowRepositoryFactory;
import ai.mindconnect.workflow.persistence.port.WorkflowDataRepository;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Over REST a workflow the caller may not read does not exist — not listed, 404 to read, change, delete or
 * run — and running one the caller may read but not use is a 403, as its chat tool is refused. The run check
 * is the agents' side's: {@code USE} on the workflow, as {@code AccessRunCheck} asks it.
 */
class WorkflowAccessOverRestTest {

    @TempDir
    Path instances;

    /** {@code secret} is neither read nor used, {@code premium} read but not used, the rest allowed. */
    private final AccessGuard guard = new AccessGuard() {
        @Override
        public boolean allows(AccessAction action, AccessResource what) {
            String id = what instanceof AccessResource.Workflow workflow ? workflow.id() : "";
            return !id.equals("secret") && !(id.equals("premium") && action == AccessAction.USE);
        }

        @Override
        public boolean allows(UserId user, AccessAction action, AccessResource what) {
            return allows(action, what);
        }

        @Override
        public void require(AccessAction action, AccessResource what) {
            if (!allows(action, what)) {
                throw new AccessDeniedException(AccessPrincipal.of(Scope.local()), action, what);
            }
        }
    };

    private final RunCheck useCheck = id -> guard.require(AccessAction.USE, AccessResource.Workflow.of(id));

    @Test
    void a_workflow_one_may_not_read_does_not_exist_and_one_one_may_not_use_does_not_run() throws Exception {
        JsonMapperFactory mappers = new JsonMapperFactory(List.of());
        InMemoryWorkflowRepositoryFactory stores = new InMemoryWorkflowRepositoryFactory(instances, () -> "local",
                mappers);
        WorkflowDataRepository stored = stores.workflowDataRepository();
        for (String id : List.of("secret", "premium", "open")) {
            WorkflowData workflow = new WorkflowData();
            workflow.setName(id);
            stored.save(id, workflow);
        }
        WorkflowAdminService service = new WorkflowAdminService(
                new ReadCheckedWorkflowRepository(stored, () -> Optional.of(guard)),
                stores.workflowInstanceRepository(), Map::of, useCheck, mappers);
        MockMvc mvc = MockMvcBuilders.standaloneSetup(new WorkflowApiController(service, mappers))
                .setControllerAdvice(new ApiErrorAdvice(), new AccessDeniedAdvice()).build();

        mvc.perform(get("/api/workflows")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data[*].id", Matchers.containsInAnyOrder("premium", "open")));
        mvc.perform(get("/api/workflows/secret")).andExpect(status().isNotFound());
        String document = mvc.perform(get("/api/workflows/open")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        mvc.perform(put("/api/workflows/secret").contentType(MediaType.APPLICATION_JSON).content(document))
                .andExpect(status().isNotFound());
        mvc.perform(delete("/api/workflows/secret")).andExpect(status().isNotFound());
        mvc.perform(post("/api/workflows/secret/run")).andExpect(status().isNotFound());
        mvc.perform(post("/api/workflows/premium/run")).andExpect(status().isForbidden());
        mvc.perform(post("/api/workflows/open/run")).andExpect(status().isOk());
        assertThat(stored.findById("secret")).get().extracting(WorkflowData::getName).isEqualTo("secret");
    }

    @Test
    void a_run_streams_its_frames_in_the_envelope_of_every_stream() throws Exception {
        JsonMapperFactory mappers = new JsonMapperFactory(List.of());
        InMemoryWorkflowRepositoryFactory stores = new InMemoryWorkflowRepositoryFactory(instances, () -> "local",
                mappers);
        WorkflowDataRepository stored = stores.workflowDataRepository();
        WorkflowData workflow = new WorkflowData();
        workflow.setName("open");
        stored.save("open", workflow);
        WorkflowAdminService service = new WorkflowAdminService(stored, stores.workflowInstanceRepository(),
                Map::of, RunCheck.NONE, mappers);
        MockMvc mvc = MockMvcBuilders.standaloneSetup(new WorkflowApiController(service, mappers)).build();

        var response = mvc.perform(post("/api/workflows/open/run/stream")).andReturn().getResponse();
        long until = System.currentTimeMillis() + 5_000;
        while (!response.getContentAsString().contains("\"result\"") && System.currentTimeMillis() < until) {
            Thread.sleep(20);
        }

        String body = response.getContentAsString();
        assertThat(body).doesNotContain("event:");
        String last = body.lines().filter(line -> line.startsWith("data:")).reduce((first, second) -> second)
                .orElseThrow().substring("data:".length());
        JsonNode event = new ObjectMapper().readTree(last)
                .path("event");
        assertThat(event.path("type").asText()).isEqualTo("result");
        assertThat(event.path("outcome").asText()).isEqualTo("success");
    }
}
