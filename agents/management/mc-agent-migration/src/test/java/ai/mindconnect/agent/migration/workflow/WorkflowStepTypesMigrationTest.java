package ai.mindconnect.agent.migration.workflow;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import ai.mindconnect.agent.migration.adapter.file.FileStoredDocuments;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.jackson.JsonMapperFactory;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Workflow definitions on files as the versions before wrote them, steps named by class. */
class WorkflowStepTypesMigrationTest {

    private static final ScopeSupplier SCOPE = ScopeSupplier.withHome(new Namespace("local"));

    private final ObjectMapper json = new JsonMapperFactory(List.of()).create();

    @TempDir
    Path data;

    private WorkflowStepTypesMigration migration(ScopeSupplier scope) {
        return new WorkflowStepTypesMigration(new FileStoredDocuments(data, json, scope));
    }

    private Path stored(String namespace, String id, String resource) throws Exception {
        Path file = data.resolve(namespace).resolve("workflows").resolve(id + ".json");
        Files.createDirectories(file.getParent());
        try (InputStream in = getClass().getResourceAsStream(resource)) {
            Files.copy(in, file);
        }
        return file;
    }

    private JsonNode resource(String resource) throws Exception {
        try (InputStream in = getClass().getResourceAsStream(resource)) {
            return json.readTree(in);
        }
    }

    @Test
    void it_runs_after_the_stored_keys_migration_of_0_9_0() {
        assertThat(migration(SCOPE).version()).isEqualTo("0.9.0");
        assertThat(migration(SCOPE).id()).isGreaterThan("stored-keys-follow-java-names");
    }

    @Test
    void workflows_stored_by_class_name_are_stored_by_type_id() throws Exception {
        Path words = stored("local", "word-to-markdown", "/stored-before-type-ids/word-to-markdown.json");
        Path form = stored("local", "form-demo", "/stored-before-type-ids/form-demo.json");
        Path current = stored("local", "current", "/stored-by-type-id/form-demo.json");
        String currentText = Files.readString(current);
        Path elsewhere = stored("other", "word-to-markdown", "/stored-before-type-ids/word-to-markdown.json");

        assertThat(migration(SCOPE).migrate()).isEqualTo("Named the steps by type id in 2 workflow(s)");

        assertThat(json.readTree(words.toFile())).isEqualTo(resource("/stored-by-type-id/word-to-markdown.json"));
        assertThat(json.readTree(form.toFile())).isEqualTo(resource("/stored-by-type-id/form-demo.json"));
        assertThat(Files.readString(words)).doesNotContain("@class").contains("\"type\" : \"toolcall\"")
                .contains("\"type\" : \"agentcall\"");
        assertThat(json.readTree(words.toFile()).fieldNames().next()).isEqualTo("type");
        assertThat(Files.readString(current)).as("the current form is left as it is").isEqualTo(currentText);
        assertThat(Files.readString(elsewhere)).as("another namespace waits for its own run").contains("@class");
        assertThat(migration(SCOPE).migrate()).as("a second run").contains("in 0 workflow(s)");
        assertThat(migration(ScopeSupplier.withHome(new Namespace("other"))).migrate()).contains("in 1 workflow(s)");
    }

    @Test
    void a_step_class_a_plugin_brought_keeps_its_class_name_as_its_type() throws Exception {
        ObjectNode workflow = (ObjectNode) json.readTree("""
                {"@class": "ai.mindconnect.workflow.domain.WorkflowData", "name": "w",
                 "steps": [{"name": "up", "@class": "com.example.workflow.UppercaseData", "text": "owl",
                            "type": "uppercase"}],
                 "type": "workflow"}""");

        assertThat(WorkflowStepTypesMigration.rewrite(workflow)).isTrue();

        assertThat(workflow).isEqualTo(json.readTree("""
                {"type": "workflow", "name": "w",
                 "steps": [{"type": "com.example.workflow.UppercaseData", "name": "up", "text": "owl"}]}"""));
        assertThat(workflow.get("steps").get(0).fieldNames()).toIterable().containsExactly("type", "name", "text");
        assertThat(WorkflowStepTypesMigration.rewrite(workflow)).as("nothing left to do").isFalse();
    }

    @Test
    void a_namespace_without_workflows_has_nothing_to_migrate() {
        assertThat(migration(SCOPE).migrate()).isEqualTo("Named the steps by type id in 0 workflow(s)");
    }
}
