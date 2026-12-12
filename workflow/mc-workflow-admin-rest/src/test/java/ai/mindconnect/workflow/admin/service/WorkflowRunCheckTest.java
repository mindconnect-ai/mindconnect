package ai.mindconnect.workflow.admin.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.workflow.admin.run.RunCheck;
import ai.mindconnect.workflow.domain.WorkflowData;
import ai.mindconnect.workflow.persist.WorkflowInstanceSnapshot;
import ai.mindconnect.workflow.persistence.memory.InMemoryWorkflowRepositoryFactory;

/** A run and a resume ask the host's {@link RunCheck} by the id the workflow is stored under, before anything runs. */
class WorkflowRunCheckTest {

    @TempDir
    Path instances;

    private final List<String> asked = new CopyOnWriteArrayList<>();
    private final RunCheck secretRefused = id -> {
        asked.add(id);
        if (id.equals("secret")) {
            throw new IllegalStateException("may not run " + id);
        }
    };

    @Test
    void a_run_and_a_resume_are_asked_about_by_the_stored_id() {
        JsonMapperFactory mappers = new JsonMapperFactory(List.of());
        InMemoryWorkflowRepositoryFactory stores = new InMemoryWorkflowRepositoryFactory(instances, () -> "local",
                mappers);
        WorkflowAdminService service = new WorkflowAdminService(stores.workflowDataRepository(),
                stores.workflowInstanceRepository(), Map::of, secretRefused, mappers);
        WorkflowData named = new WorkflowData();
        named.setName("Payroll run");

        assertThatThrownBy(() -> service.run("secret", named, Map.of(), null, false))
                .hasMessage("may not run secret");
        assertThatThrownBy(() -> service.resume("secret", named, new WorkflowInstanceSnapshot(), Map.of()))
                .hasMessage("may not run secret");
        assertThat(service.run("open", named, Map.of(), null, false)).isNotNull();
        assertThat(asked).containsExactly("secret", "secret", "open");
    }
}
