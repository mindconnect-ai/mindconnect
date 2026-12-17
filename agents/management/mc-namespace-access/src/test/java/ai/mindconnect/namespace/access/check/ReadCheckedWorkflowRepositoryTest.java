package ai.mindconnect.namespace.access.check;

import ai.mindconnect.common.NotFoundException;
import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.access.domain.AccessDeniedException;
import ai.mindconnect.workflow.domain.WorkflowData;
import ai.mindconnect.workflow.persistence.memory.InMemoryWorkflowDataRepository;
import ai.mindconnect.workflow.persistence.port.WorkflowDataRepository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The workflows as a host hands them to its doors, over the store the access plugin decorates: a workflow is
 * saved and deleted where it may be managed; one that may not be read is not there: not listed, not found, none
 * to change; a delete is told to the follower after the write, a save is not — a workflow's id is its name.
 */
class ReadCheckedWorkflowRepositoryTest {

    private final WorkflowDataRepository stored = new InMemoryWorkflowDataRepository();
    private final RecordingAccessGuard follower = new RecordingAccessGuard();

    @Test
    void a_delete_is_told_a_save_and_a_delete_of_nothing_are_not() {
        WorkflowDataRepository workflows = checked(Set.of("payroll"), Set.of());
        workflows.save("payroll", new WorkflowData());
        workflows.save("payroll", new WorkflowData());

        assertThat(workflows.delete("payroll")).isTrue();
        assertThat(workflows.delete("payroll")).isFalse();

        assertThat(follower.told).containsExactly("deleted Workflow[id=payroll]");
    }

    @Test
    void saving_and_deleting_need_managing_the_workflow() {
        stored.save("payroll", new WorkflowData());
        WorkflowDataRepository workflows = checked(Set.of(), Set.of());

        assertThatThrownBy(() -> workflows.save("new", new WorkflowData())).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> workflows.save("payroll", new WorkflowData())).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> workflows.delete("payroll")).isInstanceOf(AccessDeniedException.class);
        assertThat(stored.listIds()).containsExactly("payroll");
        assertThat(follower.told).isEmpty();
    }

    @Test
    void a_workflow_one_may_not_read_is_none_to_change_or_delete() {
        stored.save("secret", new WorkflowData());
        WorkflowDataRepository workflows = checked(Set.of("secret"), Set.of("secret"));

        assertThatThrownBy(() -> workflows.save("secret", new WorkflowData()))
                .isInstanceOf(NotFoundException.class).hasMessage("Workflow not found: secret");
        assertThat(workflows.delete("secret")).isFalse();
        assertThat(stored.exists("secret")).isTrue();
        assertThat(follower.told).isEmpty();
    }

    @Test
    void a_workflow_one_may_not_read_is_neither_listed_nor_found() {
        stored.save("secret", new WorkflowData());
        stored.save("open", new WorkflowData());
        WorkflowDataRepository workflows = checked(Set.of(), Set.of("secret"));

        assertThat(workflows.listIds()).containsExactly("open");
        assertThat(workflows.findById("secret")).isEmpty();
        assertThat(workflows.exists("secret")).isFalse();
        assertThat(workflows.findById("open")).isPresent();
    }

    /** The door over the store as the access plugin decorates it, both asking the same guard. */
    private WorkflowDataRepository checked(Set<String> managed, Set<String> hidden) {
        NameAccessGuard guard = new NameAccessGuard(managed, hidden);
        return new ReadCheckedWorkflowRepository(new AccessCheckedWorkflowRepository(stored, guard, follower),
                () -> Optional.of(guard));
    }
}
