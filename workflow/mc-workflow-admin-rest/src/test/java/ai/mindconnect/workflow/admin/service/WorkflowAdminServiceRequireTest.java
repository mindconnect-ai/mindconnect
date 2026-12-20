package ai.mindconnect.workflow.admin.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;

import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.workflow.admin.run.RunCheck;
import ai.mindconnect.workflow.domain.HaltData;
import ai.mindconnect.workflow.domain.WorkflowData;
import ai.mindconnect.workflow.persistence.port.WorkflowDataRepository;

/**
 * Opening a workflow — to view it, to run it — names its unnamed steps the same at every load and writes nothing:
 * whoever may run a workflow but not change it opens a hand-written one all the same.
 */
class WorkflowAdminServiceRequireTest {

    @Test
    void opening_a_workflow_with_unnamed_steps_names_them_alike_each_time_and_saves_nothing() {
        // A store as a file is: each load a fresh copy of the hand-written workflow, and no save allowed.
        WorkflowDataRepository stored = new WorkflowDataRepository() {
            @Override
            public List<String> listIds() {
                return List.of("payroll");
            }

            @Override
            public Optional<WorkflowData> findById(String id) {
                WorkflowData handWritten = new WorkflowData();
                handWritten.setSteps(new ArrayList<>(List.of(new HaltData(), new HaltData())));
                return Optional.of(handWritten);
            }

            @Override
            public void save(String id, WorkflowData workflow) {
                throw new IllegalStateException("may not change " + id);
            }

            @Override
            public boolean delete(String id) {
                throw new IllegalStateException("may not delete " + id);
            }
        };
        WorkflowAdminService service = new WorkflowAdminService(stored, null, null, RunCheck.NONE, new JsonMapperFactory(List.of()));

        List<String> first = names(service.require("payroll"));
        List<String> again = names(service.require("payroll"));

        assertThat(first).doesNotContainNull().doesNotHaveDuplicates().isEqualTo(again);
    }

    private static List<String> names(WorkflowData workflow) {
        return workflow.getSteps().stream().map(step -> step.getName()).toList();
    }
}
