package ai.mindconnect.agent.starter.workflow;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

import org.hamcrest.Matchers;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessDeniedException;
import ai.mindconnect.agent.access.domain.AccessPrincipal;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.port.in.AccessGuard;
import ai.mindconnect.agent.host.workflow.AccessRunCheck;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.namespace.access.check.AccessCheckedWorkflowInstanceRepository;
import ai.mindconnect.workflow.admin.api.WorkflowApiController;
import ai.mindconnect.workflow.admin.service.WorkflowAdminService;
import ai.mindconnect.workflow.domain.HaltData;
import ai.mindconnect.workflow.domain.WorkflowData;
import ai.mindconnect.workflow.persistence.memory.InMemoryWorkflowRepositoryFactory;
import ai.mindconnect.workflow.persistence.port.WorkflowDataRepository;
import ai.mindconnect.workflow.persistence.port.WorkflowInstanceRepository;

/**
 * The runs of a stored workflow over REST, as {@link AccessRunCheck} and the checked run store
 * ({@link AccessCheckedWorkflowInstanceRepository}) rule them: a run is seen by whoever
 * started it and by those overseeing the namespace, both only with READ on the workflow; deleted by whoever
 * started it or may manage the workflow; resumed by those who may see it and use the workflow. One that may
 * not be seen is not there — not listed, 404. A run kept before runs named their stored workflow and their
 * starter is known only by its workflow's name, which may be another workflow's id: only the overseers see,
 * delete and resume it — the workflow's managers not —, and it resumes by that name, as before.
 */
class WorkflowRunAccessOverRestTest {

    @TempDir
    Path data;

    /** Whom the request runs for. */
    private volatile String user;

    /**
     * alice and bob read and use {@code flow}; olga oversees the namespace and reads it, otto oversees it and
     * reads and uses it; mia reads, uses and manages it.
     */
    private final AccessGuard guard = new AccessGuard() {
        @Override
        public boolean allows(AccessAction action, AccessResource what) {
            return allows(UserId.of(user), action, what);
        }

        @Override
        public boolean allows(UserId who, AccessAction action, AccessResource what) {
            if (what.equals(AccessResource.Session.any())) {
                return Set.of("olga", "otto").contains(who.value()) && action == AccessAction.READ;
            }
            if (!(what instanceof AccessResource.Workflow)) {
                return false;
            }
            Set<AccessAction> granted = switch (who.value()) {
                case "alice", "bob", "otto" -> Set.of(AccessAction.READ, AccessAction.USE);
                case "olga" -> Set.of(AccessAction.READ);
                case "mia" -> Set.of(AccessAction.READ, AccessAction.USE, AccessAction.MANAGE);
                default -> Set.of();
            };
            return granted.contains(action);
        }

        @Override
        public void require(AccessAction action, AccessResource what) {
            if (!allows(action, what)) {
                throw new AccessDeniedException(AccessPrincipal.of(Scope.local()), action, what);
            }
        }
    };

    private final ObjectMapper json = new ObjectMapper();
    private WorkflowInstanceRepository instances;
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        JsonMapperFactory mappers = new JsonMapperFactory(List.of());
        InMemoryWorkflowRepositoryFactory stores = new InMemoryWorkflowRepositoryFactory(data, () -> "local", mappers);
        WorkflowData flow = new WorkflowData();
        flow.setName("Flow Display");
        HaltData wait = new HaltData();
        wait.setName("wait");
        flow.getSteps().add(wait);
        WorkflowDataRepository workflows = stores.workflowDataRepository();
        workflows.save("flow", flow);
        instances = stores.workflowInstanceRepository();
        WorkflowInstanceRepository checked = new AccessCheckedWorkflowInstanceRepository(instances, guard,
                () -> user == null ? Scope.system(Namespace.DEFAULT) : Scope.of(Namespace.DEFAULT, UserId.of(user)));
        WorkflowAdminService service = new WorkflowAdminService(workflows, checked,
                Map::of, new AccessRunCheck(() -> Optional.of(guard), () -> Optional.ofNullable(user).map(UserId::of)),
                mappers);
        mvc = MockMvcBuilders.standaloneSetup(new WorkflowApiController(service, mappers))
                .setControllerAdvice(new Forbidden()).build();
    }

    @Test
    void a_run_is_seen_by_its_starter_and_the_overseers_and_deleted_by_its_starter_and_the_managers()
            throws Exception {
        String alices = start("alice");
        assertThat(instances.findById(alices)).get().satisfies(run -> {
            assertThat(run.getWorkflowId()).isEqualTo("flow");
            assertThat(run.getStartedBy()).isEqualTo("alice");
        });

        as("bob");
        mvc.perform(get("/api/workflows/flow/instances")).andExpect(jsonPath("$.data").isEmpty());
        mvc.perform(get("/api/workflow-instances/" + alices)).andExpect(status().isNotFound());
        mvc.perform(post("/api/workflow-instances/" + alices + "/resume")).andExpect(status().isNotFound());
        mvc.perform(delete("/api/workflow-instances/" + alices)).andExpect(status().isNotFound());

        as("mia");
        mvc.perform(get("/api/workflow-instances/" + alices)).andExpect(status().isNotFound());

        as("olga");
        mvc.perform(get("/api/workflows/flow/instances"))
                .andExpect(jsonPath("$.data[*].instanceId", Matchers.contains(alices)))
                .andExpect(jsonPath("$.data[0].startedBy").value("alice"))
                .andExpect(jsonPath("$.data[0].workflowId").value("flow"));
        mvc.perform(get("/api/workflow-instances/" + alices)).andExpect(status().isOk());
        mvc.perform(post("/api/workflow-instances/" + alices + "/resume")).andExpect(status().isForbidden());
        mvc.perform(delete("/api/workflow-instances/" + alices)).andExpect(status().isForbidden());

        as("alice");
        mvc.perform(get("/api/workflow-instances/" + alices)).andExpect(status().isOk());
        mvc.perform(post("/api/workflow-instances/" + alices + "/resume")).andExpect(status().isOk())
                .andExpect(jsonPath("$.outcome").value("success"));
        assertThat(instances.findById(alices)).get().satisfies(run -> {
            assertThat(run.getWorkflowId()).isEqualTo("flow");
            assertThat(run.getStartedBy()).as("a resume keeps whom the run was started for").isEqualTo("alice");
        });
        mvc.perform(delete("/api/workflow-instances/" + alices)).andExpect(status().isNoContent());

        String bobs = start("bob");
        as("mia");
        mvc.perform(delete("/api/workflow-instances/" + bobs)).andExpect(status().isNotFound());
        as("olga");
        mvc.perform(delete("/api/workflow-instances/" + bobs)).andExpect(status().isForbidden());
        as(null);
        mvc.perform(get("/api/workflow-instances/" + bobs)).andExpect(status().isOk());
        mvc.perform(delete("/api/workflow-instances/" + bobs)).andExpect(status().isNoContent());
    }

    @Test
    void an_older_run_is_only_the_overseers_and_resumes_by_its_name() throws Exception {
        String first = older(start("alice"));
        String second = older(start("alice"));

        as("alice");
        mvc.perform(get("/api/workflows/flow/instances")).andExpect(jsonPath("$.data").isEmpty());
        mvc.perform(get("/api/workflow-instances/" + first)).andExpect(status().isNotFound());
        mvc.perform(delete("/api/workflow-instances/" + first)).andExpect(status().isNotFound());

        as("olga");
        mvc.perform(get("/api/workflows/flow/instances"))
                .andExpect(jsonPath("$.data[*].instanceId", Matchers.containsInAnyOrder(first, second)))
                .andExpect(jsonPath("$.data[0].startedBy").doesNotExist());
        mvc.perform(delete("/api/workflow-instances/" + second)).andExpect(status().isNoContent());

        as("mia");
        mvc.perform(get("/api/workflows/flow/instances")).andExpect(jsonPath("$.data").isEmpty());
        mvc.perform(get("/api/workflow-instances/" + first)).andExpect(status().isNotFound());
        mvc.perform(post("/api/workflow-instances/" + first + "/resume")).andExpect(status().isNotFound());
        mvc.perform(delete("/api/workflow-instances/" + first)).andExpect(status().isNotFound());

        as("otto");
        mvc.perform(get("/api/workflow-instances/" + first)).andExpect(status().isOk());
        mvc.perform(post("/api/workflow-instances/" + first + "/resume")).andExpect(status().isOk())
                .andExpect(jsonPath("$.outcome").value("success"));
        assertThat(instances.findById(first)).get().satisfies(run -> {
            assertThat(run.getWorkflowId()).as("from now on it names its stored workflow").isEqualTo("flow");
            assertThat(run.getStartedBy()).isNull();
        });
        mvc.perform(delete("/api/workflow-instances/" + first)).andExpect(status().isNoContent());
    }

    /** Runs {@code flow} for {@code who} until it halts; the run's id. */
    private String start(String who) throws Exception {
        as(who);
        String body = mvc.perform(post("/api/workflows/flow/run")).andExpect(status().isOk())
                .andExpect(jsonPath("$.outcome").value("halted"))
                .andReturn().getResponse().getContentAsString();
        return json.readTree(body).get("instanceId").asText();
    }

    /**
     * Rewrites the stored run as runs were kept before they named their stored workflow and their starter:
     * without either field, and under the name of a workflow whose name was its id.
     */
    private String older(String instanceId) throws Exception {
        Path file;
        try (Stream<Path> files = Files.walk(data)) {
            file = files.filter(p -> p.getFileName().toString().equals(instanceId + ".json")).findFirst().orElseThrow();
        }
        ObjectNode stored = (ObjectNode) json.readTree(file.toFile());
        stored.remove(List.of("workflowId", "startedBy"));
        stored.put("workflowName", "flow");
        json.writeValue(file.toFile(), stored);
        assertThat(instances.findById(instanceId)).get().satisfies(run -> {
            assertThat(run.getWorkflowId()).isNull();
            assertThat(run.getStartedBy()).isNull();
        });
        return instanceId;
    }

    private void as(String who) {
        user = who;
    }

    /** A refusal is a 403, as the host's advice answers it. */
    @RestControllerAdvice
    static class Forbidden {
        @ExceptionHandler(AccessDeniedException.class)
        ResponseEntity<Void> refused() {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        }
    }
}
