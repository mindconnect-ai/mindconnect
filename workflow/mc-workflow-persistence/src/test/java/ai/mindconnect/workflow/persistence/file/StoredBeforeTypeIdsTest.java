package ai.mindconnect.workflow.persistence.file;

import ai.mindconnect.common.crypto.Sha256;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.workflow.domain.WorkflowData;
import ai.mindconnect.workflow.execution.DefaultWorkflowContextFactory;
import ai.mindconnect.workflow.execution.WorkflowExecutorService;
import ai.mindconnect.workflow.execution.WorkflowInstance;
import ai.mindconnect.workflow.execution.WorkflowResult;
import ai.mindconnect.workflow.jackson.JsonWorkflowConfigurer;
import ai.mindconnect.workflow.persist.DefinitionFingerprint;
import ai.mindconnect.workflow.persist.WorkflowInstanceSnapshot;
import ai.mindconnect.workflow.persist.WorkflowInstanceSnapshots;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** Workflows the file store kept when steps were stored by class name. */
class StoredBeforeTypeIdsTest {

    @TempDir
    Path base;

    private FileWorkflowDataRepository store() {
        return new FileWorkflowDataRepository(base, () -> "local", new JsonMapperFactory(List.of()));
    }

    private Path keptBefore(String id) throws Exception {
        Path file = FileWorkflowDataRepository.directory(base, "local").resolve(id + ".json");
        Files.createDirectories(file.getParent());
        try (InputStream in = getClass().getResourceAsStream("/stored-before-type-ids/" + id + ".json")) {
            Files.copy(in, file);
        }
        return file;
    }

    @Test
    void a_workflow_stored_by_class_name_loads_runs_and_is_saved_by_type_id() throws Exception {
        Path file = keptBefore("classify-numbers");
        assertThat(Files.readString(file)).contains("\"@class\"");

        WorkflowData workflow = store().findById("classify-numbers").orElseThrow();
        DefaultWorkflowContextFactory withJsonLiterals = new DefaultWorkflowContextFactory();
        new JsonWorkflowConfigurer(new JsonMapperFactory(List.of())).configure(withJsonLiterals);
        WorkflowResult result = new WorkflowExecutorService(withJsonLiterals).executeWorkflow(workflow, Map.of());

        assertThat(result.isSuccess()).as(result.failureMessage()).isTrue();
        assertThat(result.getResult()).isEqualTo("small:1, BIG:6, small:3, BIG:9");

        store().save("classify-numbers", workflow);
        assertThat(Files.readString(file)).doesNotContain("@class")
                .contains("\"type\" : \"foreach\"").contains("\"type\" : \"if\"");
        assertThat(store().findById("classify-numbers")).contains(workflow);
    }

    @Test
    void a_run_halted_before_resumes_after_its_definition_is_saved_by_type_id() throws Exception {
        keptBefore("approval");
        WorkflowData before = store().findById("approval").orElseThrow();
        assertThat(DefinitionFingerprint.of(before))
                .as("the fingerprint a halted run stored before: built from the same type ids")
                .isEqualTo(Sha256.hex("[assignvariables:request,block:await-approval[halt:wait-for-human,],"
                        + "code:record-decision,]"));
        WorkflowResult halted = new WorkflowExecutorService(new DefaultWorkflowContextFactory())
                .executeWorkflow(before, Map.of());
        WorkflowInstanceSnapshot snapshot = WorkflowInstanceSnapshots.capture(halted.getInstance(), 1L);

        store().save("approval", before);
        WorkflowData after = store().findById("approval").orElseThrow();

        WorkflowInstance restored = WorkflowInstanceSnapshots.restore(after, snapshot,
                new DefaultWorkflowContextFactory().instantiate("resumed"));
        WorkflowResult resumed = new WorkflowExecutorService(new DefaultWorkflowContextFactory())
                .continueWorkflow(restored, Map.of("approver", "Ada", "verdict", "approve"));
        assertThat(resumed.isSuccess()).as(resumed.failureMessage()).isTrue();
    }
}
