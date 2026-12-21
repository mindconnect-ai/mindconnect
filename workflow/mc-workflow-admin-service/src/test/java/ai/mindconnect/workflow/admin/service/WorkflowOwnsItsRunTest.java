package ai.mindconnect.workflow.admin.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.workflow.admin.run.RunCheck;
import ai.mindconnect.workflow.domain.WorkflowData;
import ai.mindconnect.workflow.persist.WorkflowInstanceSnapshot;
import ai.mindconnect.workflow.persistence.memory.InMemoryWorkflowRepositoryFactory;
import ai.mindconnect.workflow.persistence.port.WorkflowInstanceRepository;

/**
 * A run is there only under its own workflow — asked for under another it is neither seen, continued nor
 * deleted — and goes with its workflow when that is deleted.
 */
class WorkflowOwnsItsRunTest {

    @TempDir
    Path instances;

    private WorkflowInstanceRepository runs;
    private WorkflowAdminService service;

    @BeforeEach
    void setUp() {
        JsonMapperFactory mappers = new JsonMapperFactory(List.of());
        InMemoryWorkflowRepositoryFactory stores = new InMemoryWorkflowRepositoryFactory(instances, () -> "local",
                mappers);
        runs = stores.workflowInstanceRepository();
        service = new WorkflowAdminService(stores.workflowDataRepository(), runs, null, RunCheck.NONE, mappers);
        service.save("a", new WorkflowData());
        service.save("b", new WorkflowData());
    }

    @Test
    void a_run_asked_for_under_another_workflow_is_not_there() {
        String run = runs.save(runOf("a"));

        assertThatThrownBy(() -> service.requireInstance("b", run)).isInstanceOf(NoSuchInstanceException.class);
        assertThatThrownBy(() -> service.requireHalted("b", run)).isInstanceOf(NoSuchInstanceException.class);
        assertThat(service.deleteInstance("b", run)).isFalse();
        assertThat(runs.findById(run)).isPresent();

        assertThat(service.requireInstance("a", run).getInstanceId()).isEqualTo(run);
        assertThat(service.requireHalted("a", run).getInstanceId()).isEqualTo(run);
        assertThat(service.deleteInstance("a", run)).isTrue();
        assertThat(runs.findById(run)).isEmpty();
    }

    @Test
    void a_run_naming_no_workflow_is_there_under_the_one_asked() {
        String run = runs.save(runOf(null));

        assertThat(service.requireInstance("b", run).getInstanceId()).isEqualTo(run);
        assertThat(service.deleteInstance("b", run)).isTrue();
    }

    @Test
    void a_deleted_workflow_takes_its_runs_along() {
        runs.save(runOf("a"));
        runs.save(runOf("a"));
        String other = runs.save(runOf("b"));

        assertThat(service.delete("a")).isTrue();

        assertThat(runs.findByWorkflow("a")).isEmpty();
        assertThat(runs.findById(other)).isPresent();
    }

    @Test
    void a_workflow_that_was_not_deleted_keeps_its_runs() {
        String run = runs.save(runOf("gone"));

        assertThat(service.delete("gone")).isFalse();

        assertThat(runs.findById(run)).isPresent();
    }

    private static WorkflowInstanceSnapshot runOf(String workflowId) {
        WorkflowInstanceSnapshot snapshot = new WorkflowInstanceSnapshot();
        snapshot.setWorkflowId(workflowId);
        return snapshot;
    }
}
