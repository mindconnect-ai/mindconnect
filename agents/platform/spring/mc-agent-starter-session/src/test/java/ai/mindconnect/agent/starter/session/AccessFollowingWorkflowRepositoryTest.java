package ai.mindconnect.agent.starter.session;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Optional;

import org.junit.jupiter.api.Test;

import ai.mindconnect.workflow.domain.WorkflowData;
import ai.mindconnect.workflow.persistence.memory.InMemoryWorkflowDataRepository;
import ai.mindconnect.workflow.persistence.port.WorkflowDataRepository;

/** A workflow deleted is told to the access guard, so that the grants on its id go with it; a save is not. */
class AccessFollowingWorkflowRepositoryTest {

    private final RecordingAccessGuard guard = new RecordingAccessGuard();
    private final WorkflowDataRepository workflows = new AccessFollowingWorkflowRepository(
            new InMemoryWorkflowDataRepository(), () -> Optional.of(guard));

    @Test
    void a_delete_is_told_a_save_and_a_delete_of_nothing_are_not() {
        workflows.save("payroll", new WorkflowData());
        workflows.save("payroll", new WorkflowData());

        assertThat(workflows.delete("payroll")).isTrue();
        assertThat(workflows.delete("payroll")).isFalse();

        assertThat(guard.told).containsExactly("deleted Workflow[id=payroll]");
    }
}
