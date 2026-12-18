package ai.mindconnect.workflow.persistence.file;

import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.workflow.domain.WorkflowData;
import ai.mindconnect.workflow.jackson.JacksonWorkflowSerializer;
import ai.mindconnect.workflow.jackson.WorkflowObjectMapperFactory;
import ai.mindconnect.workflow.persist.WorkflowInstanceSnapshot;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/** A file written before is read, and a save replaces it under its own name with nothing left beside it. */
class FileWorkflowFilesTest {

    private static final JsonMapperFactory JSON = new JsonMapperFactory(List.of());

    @TempDir
    Path baseDir;

    @Test
    void a_definition_written_before_is_read_and_replaced_under_its_name() throws Exception {
        JacksonWorkflowSerializer serializer = new JacksonWorkflowSerializer(WorkflowObjectMapperFactory.create(JSON));
        Path file = baseDir.resolve("test/workflows/approval.json");
        serializer.write(workflow("approval", "first"), file);
        FileWorkflowDataRepository repository = new FileWorkflowDataRepository(baseDir, () -> "test", JSON);

        assertThat(repository.findById("approval")).get().extracting(WorkflowData::getWorkflowType)
                .isEqualTo("first");

        repository.save("approval", workflow("approval", "second"));

        assertThat(repository.findById("approval")).get().extracting(WorkflowData::getWorkflowType)
                .isEqualTo("second");
        assertThat(namesIn(file.getParent())).containsExactly("approval.json");
    }

    @Test
    void an_instance_written_before_is_read_and_replaced_under_its_name() throws Exception {
        Path file = baseDir.resolve("test/workflows/instances/run-1.json");
        Files.createDirectories(file.getParent());
        Files.writeString(file, new SnapshotSerializer(JSON).toJson(snapshot("run-1", 1_000L)), StandardCharsets.UTF_8);
        FileWorkflowInstanceRepository repository = new FileWorkflowInstanceRepository(baseDir, () -> "test", JSON);

        assertThat(repository.findById("run-1")).get().extracting(WorkflowInstanceSnapshot::getSuspendedAt)
                .isEqualTo(1_000L);

        repository.save(snapshot("run-1", 2_000L));

        assertThat(repository.findById("run-1")).get().extracting(WorkflowInstanceSnapshot::getSuspendedAt)
                .isEqualTo(2_000L);
        assertThat(namesIn(file.getParent())).containsExactly("run-1.json");
    }

    private static WorkflowData workflow(String name, String type) {
        WorkflowData wf = new WorkflowData();
        wf.setName(name);
        wf.setWorkflowType(type);
        wf.setSteps(new ArrayList<>());
        return wf;
    }

    private static WorkflowInstanceSnapshot snapshot(String id, long suspendedAt) {
        WorkflowInstanceSnapshot snapshot = new WorkflowInstanceSnapshot();
        snapshot.setInstanceId(id);
        snapshot.setWorkflowName("approval");
        snapshot.setSuspendedAt(suspendedAt);
        return snapshot;
    }

    private static List<String> namesIn(Path dir) throws Exception {
        try (Stream<Path> files = Files.list(dir)) {
            return files.map(f -> f.getFileName().toString()).toList();
        }
    }
}
