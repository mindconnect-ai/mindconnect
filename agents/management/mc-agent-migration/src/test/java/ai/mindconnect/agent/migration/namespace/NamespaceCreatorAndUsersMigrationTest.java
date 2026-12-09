package ai.mindconnect.agent.migration.namespace;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;

import ai.mindconnect.agent.migration.adapter.file.FileNamespaceDocuments;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The migration on the namespace documents of an installation on files, as earlier versions wrote them. */
class NamespaceCreatorAndUsersMigrationTest {

    private final ObjectMapper json = new ObjectMapper();

    @TempDir
    Path data;

    private Path namespaces() throws Exception {
        return Files.createDirectories(data.resolve("system/namespaces"));
    }

    private void stored(String id, String document) throws Exception {
        Files.writeString(namespaces().resolve(id + ".json"), document);
    }

    private String read(String id) throws Exception {
        return json.readTree(namespaces().resolve(id + ".json").toFile()).toString();
    }

    private NamespaceCreatorAndUsersMigration migration() {
        return new NamespaceCreatorAndUsersMigration(new FileNamespaceDocuments(data, json));
    }

    @Test
    void it_runs_with_the_migrations_of_0_9_0() {
        assertThat(migration().version()).isEqualTo("0.9.0");
    }

    @Test
    void owner_becomes_created_by_and_members_become_users() throws Exception {
        // What a version before the two lists wrote.
        stored("old", """
                {"id":"old","displayName":null,"owner":"david@local","createdAt":"2026-09-15T12:00:00Z",\
                "members":["david@local","alice@local"]}
                """);

        migration().migrate();

        assertThat(read("old")).isEqualTo("{\"id\":\"old\",\"displayName\":null,\"createdBy\":\"david@local\","
                + "\"createdAt\":\"2026-09-15T12:00:00Z\",\"users\":[\"david@local\",\"alice@local\"]}");
    }

    @Test
    void created_by_wins_over_owner_and_members_join_the_users() throws Exception {
        // What 0.8.2 wrote, with an owner left behind and a users list beside the members.
        stored("mixed", """
                {"id":"mixed","owner":"bob","createdBy":"david","createdAt":"2026-09-15T12:00:00Z",\
                "admins":["david"],"users":["carol"],"members":["david","alice","carol"]}
                """);

        migration().migrate();

        assertThat(read("mixed")).isEqualTo("{\"id\":\"mixed\",\"createdBy\":\"david\","
                + "\"createdAt\":\"2026-09-15T12:00:00Z\",\"admins\":[\"david\"],"
                + "\"users\":[\"carol\",\"david\",\"alice\"]}");
    }

    @Test
    void a_created_by_of_null_takes_the_owner() throws Exception {
        stored("nulled", """
                {"id":"nulled","createdBy":null,"owner":"david@local","createdAt":"2026-09-15T12:00:00Z"}
                """);

        migration().migrate();

        assertThat(read("nulled"))
                .isEqualTo("{\"id\":\"nulled\",\"createdBy\":\"david@local\",\"createdAt\":\"2026-09-15T12:00:00Z\"}");
    }

    @Test
    void a_document_in_the_current_form_is_not_touched() throws Exception {
        String current = """
                {
                  "id" : "team-a",
                  "createdBy" : "david@example.com",
                  "createdAt" : "2026-01-02T03:04:05Z",
                  "admins" : [ "david@example.com" ],
                  "users" : [ "anna@example.com" ]
                }
                """;
        stored("team-a", current);

        String report = migration().migrate();

        assertThat(Files.readString(namespaces().resolve("team-a.json"))).isEqualTo(current);
        assertThat(report).startsWith("Rewrote 0 ");
    }

    @Test
    void the_run_in_the_next_namespace_finds_nothing_left() throws Exception {
        stored("old", """
                {"id":"old","owner":"david@local","createdAt":"2026-09-15T12:00:00Z","members":["alice@local"]}
                """);

        assertThat(migration().migrate()).startsWith("Rewrote 1 ");
        String once = read("old");

        assertThat(migration().migrate()).startsWith("Rewrote 0 ");
        assertThat(read("old")).isEqualTo(once);
    }

    @Test
    void an_installation_without_namespaces_on_files_has_nothing_to_migrate() {
        assertThat(migration().migrate()).startsWith("Rewrote 0 ");
    }
}
