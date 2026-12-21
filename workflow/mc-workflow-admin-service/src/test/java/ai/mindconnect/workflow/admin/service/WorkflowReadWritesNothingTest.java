package ai.mindconnect.workflow.admin.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.workflow.admin.run.RunCheck;
import ai.mindconnect.workflow.domain.HaltData;
import ai.mindconnect.workflow.domain.WorkflowData;
import ai.mindconnect.workflow.persistence.memory.InMemoryWorkflowRepositoryFactory;
import ai.mindconnect.workflow.persistence.port.WorkflowDataRepository;

/**
 * Opening a workflow whose steps lack unique names names them in memory only: reading writes nothing, so one
 * who may read but not change the workflow opens it; the names are kept with the next save.
 */
class WorkflowReadWritesNothingTest {

    @TempDir
    Path data;

    @Test
    void steps_named_on_opening_are_not_saved() {
        JsonMapperFactory mappers = new JsonMapperFactory(List.of());
        WorkflowDataRepository stored = new InMemoryWorkflowRepositoryFactory(data, () -> "local", mappers)
                .workflowDataRepository();
        WorkflowData flow = new WorkflowData();
        flow.setName("flow");
        flow.getSteps().add(new HaltData());
        flow.getSteps().add(new HaltData());
        stored.save("flow", flow);
        AtomicInteger saves = new AtomicInteger();
        WorkflowDataRepository counting = new WorkflowDataRepository() {
            @Override
            public List<String> listIds() {
                return stored.listIds();
            }

            @Override
            public Optional<WorkflowData> findById(String id) {
                return stored.findById(id);
            }

            @Override
            public void save(String id, WorkflowData workflow) {
                saves.incrementAndGet();
                stored.save(id, workflow);
            }

            @Override
            public boolean delete(String id) {
                return stored.delete(id);
            }
        };
        WorkflowAdminService service = new WorkflowAdminService(counting, null, Map::of, RunCheck.NONE, mappers);

        WorkflowData opened = service.require("flow");

        assertThat(opened.getSteps()).extracting(step -> step.getName()).doesNotContainNull().doesNotHaveDuplicates();
        assertThat(saves).as("nothing written on reading").hasValue(0);
    }
}
