package ai.mindconnect.agent.migration.tool;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import ai.mindconnect.agent.jackson.IdJsonModule;
import ai.mindconnect.agent.migration.adapter.file.FileNamespaceDocuments;
import ai.mindconnect.agent.migration.adapter.file.FileStoredDocuments;
import ai.mindconnect.agent.migration.keys.StoredDocuments;
import ai.mindconnect.agent.migration.namespace.NamespaceDocuments;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.tool.adapter.file.FileToolRepository;
import ai.mindconnect.agent.tool.domain.ToolSettings;
import ai.mindconnect.jackson.JsonMapperFactory;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The document tools of 0.8 in every place an installation on files names them, and a second run that finds nothing. */
class ToolNamesMigrationTest {

    private static final ScopeSupplier SCOPE = ScopeSupplier.withHome(new Namespace("local"));

    private final ObjectMapper json = new JsonMapperFactory(List.of(new IdJsonModule())).create();

    @TempDir
    Path data;

    private void write(String path, String document) throws Exception {
        Path file = data.resolve(path);
        Files.createDirectories(file.getParent());
        Files.writeString(file, document);
    }

    private JsonNode read(String path) throws Exception {
        return json.readTree(data.resolve(path).toFile());
    }

    private ToolNamesMigration migration(FileToolRepository settings) {
        return new ToolNamesMigration(new FileStoredDocuments(data, json, SCOPE), () -> Optional.of(settings), json);
    }

    private InstallationToolNamesMigration installationMigration() {
        return new InstallationToolNamesMigration(new FileStoredDocuments(data, json, SCOPE),
                new FileNamespaceDocuments(data, json));
    }

    @Test
    void it_runs_after_the_keys_are_renamed() {
        assertThat(migration(null).id()).isGreaterThan("stored-keys-follow-java-names");
        assertThat(migration(null).version()).isEqualTo("0.9.0");
        assertThat(installationMigration().installationWide()).isTrue();
    }

    @Test
    void every_place_of_a_namespace_takes_the_new_names_and_a_second_run_finds_nothing() throws Exception {
        String agent = """
                {"name": "analyst", "instructions": "Use `read_document` or grep_document; read_document_section too.",
                 "tools": [{"name": "read_document", "metadata": {"toolBindingId": "t1", "overrides": {}}},
                           {"name": "pages", "metadata": {"overrides": {"tool": "read_document_section"}}},
                           {"name": "web_read", "metadata": {}}]}""";
        String renamed = """
                {"name": "analyst", "instructions": "Use `document_read` or document_grep; document_section_read too.",
                 "tools": [{"name": "document_read", "metadata": {"toolBindingId": "t1", "overrides": {}}},
                           {"name": "pages", "metadata": {"overrides": {"tool": "document_section_read"}}},
                           {"name": "web_read", "metadata": {}}]}""";
        write("local/sessions/s1/runtime-session.json", "{\"id\": \"s1\", \"metadata\": {\"approvedTools\": [\"bash\"],"
                + " \"activatedTools\": [\"read_document\", \"document_read\", \"grep_document\"]}, \"agent\": " + agent + "}");
        write("local/managed-agents/a1.json", "{\"id\": \"a1\", \"definition\": " + agent + ", \"status\": \"ACTIVE\"}");
        write("local/system/skills/k1.json", """
                {"id": "k1", "name": "contracts", "instructions": "Start with grep_document.",
                 "tools": ["grep_document", "file_read"]}""");
        write("local/workflows/w1.json", """
                {"id": "w1", "steps": [{"type": "toolcall", "tool": "read_document", "arguments": "{}"},
                 {"type": "agentcall", "agentSpec": {"systemPrompt": "Call read_document.",
                  "tools": [{"name": "grep_document"}, {"name": "pages", "tool": "read_document"}]}}]}""");
        FileToolRepository settings = new FileToolRepository(data, json, SCOPE);
        settings.save("grep_document", new ToolSettings(false, "Greps.", Map.of("pattern", "A regex."), null));
        settings.save("web_read", new ToolSettings(null, "Reads.", Map.of(), null));
        write("other/managed-agents/a1.json", "{\"id\": \"a1\", \"definition\": " + agent + "}");

        assertThat(migration(settings).migrate()).isEqualTo("Renamed tools and parameters in 1 session(s), 1 managed agent(s), "
                + "1 skill(s), 1 workflow(s) and the settings of 1 tool(s)");

        assertThat(read("local/sessions/s1/runtime-session.json")).isEqualTo(json.readTree(
                "{\"id\": \"s1\", \"metadata\": {\"approvedTools\": [\"bash\"], \"activatedTools\": [\"document_read\","
                        + " \"document_grep\"]}, \"agent\": " + renamed + "}"));
        assertThat(read("local/managed-agents/a1.json").get("definition")).isEqualTo(json.readTree(renamed));
        assertThat(read("local/system/skills/k1.json")).isEqualTo(json.readTree("""
                {"id": "k1", "name": "contracts", "instructions": "Start with document_grep.",
                 "tools": ["document_grep", "file_read"]}"""));
        assertThat(read("local/workflows/w1.json")).isEqualTo(json.readTree("""
                {"id": "w1", "steps": [{"type": "toolcall", "tool": "document_read", "arguments": "{}"},
                 {"type": "agentcall", "agentSpec": {"systemPrompt": "Call document_read.",
                  "tools": [{"name": "document_grep"}, {"name": "pages", "tool": "document_read"}]}}]}"""));
        assertThat(settings.getAllSettings()).containsOnlyKeys("web_read", "document_grep");
        assertThat(settings.getSettings("document_grep").description()).isEqualTo("Greps.");
        assertThat(read("other/managed-agents/a1.json").toString()).as("another namespace waits for its own run")
                .contains("read_document");

        assertThat(migration(settings).migrate()).as("a second run").isEqualTo("Renamed tools and parameters in 0 session(s), "
                + "0 managed agent(s), 0 skill(s), 0 workflow(s) and the settings of 0 tool(s)");
    }

    @Test
    void the_renamed_parameters_take_their_new_names_and_a_turned_round_one_its_value_turned_round() throws Exception {
        write("local/managed-agents/a1.json", """
                {"id": "a1", "definition": {"name": "reader", "tools": [
                  {"name": "grep_document", "metadata": {"overrides": {"fixedParameters": {"case_sensitive": true,
                   "context_lines": 0}, "requiredParameters": ["pattern", "context_lines"]}}},
                  {"name": "links", "metadata": {"overrides": {"tool": "web_read",
                   "fixedParameters": {"createLinkList": true}}}},
                  {"name": "file_read", "metadata": {"overrides": {"fixedParameters": {"context_lines": 1}}}}]}}""");
        write("local/workflows/w1.json", """
                {"id": "w1", "steps": [
                 {"type": "toolcall", "tool": "web_search", "arguments": "{\\"query\\": \\"owls\\", \\"max_results\\": 3}"},
                 {"type": "toolcall", "tool": "vector_search", "argumentValues": {"query": "${q}", "top_k": 4}},
                 {"type": "toolcall", "tool": "web_search", "arguments": "{\\"query\\": ${q}, \\"max_results\\": 3}"}]}""");
        FileToolRepository settings = new FileToolRepository(data, json, SCOPE);
        settings.save("grep_document", new ToolSettings(null, null,
                Map.of("case_sensitive", "Case matters.", "context_lines", "Lines around."), null));
        write("system/user-tools/u1.json", """
                {"id": "u1", "userId": "ada", "toolName": "web_search", "params": {"max_results": 2}}""");

        migration(settings).migrate();
        installationMigration().migrate();

        assertThat(read("local/managed-agents/a1.json").get("definition").get("tools")).isEqualTo(json.readTree("""
                [{"name": "document_grep", "metadata": {"overrides": {"fixedParameters": {"ignore_case": false,
                   "context": 0}, "requiredParameters": ["pattern", "context"]}}},
                 {"name": "links", "metadata": {"overrides": {"tool": "web_read",
                   "fixedParameters": {"create_link_list": true}}}},
                 {"name": "file_read", "metadata": {"overrides": {"fixedParameters": {"context_lines": 1}}}}]"""));
        assertThat(read("local/workflows/w1.json").get("steps")).isEqualTo(json.readTree("""
                [{"type": "toolcall", "tool": "web_search", "arguments": "{\\"query\\":\\"owls\\",\\"limit\\":3}"},
                 {"type": "toolcall", "tool": "vector_search", "argumentValues": {"query": "${q}", "limit": 4}},
                 {"type": "toolcall", "tool": "web_search", "arguments": "{\\"query\\": ${q}, \\"max_results\\": 3}"}]"""));
        assertThat(settings.getSettings("document_grep").parameterDescriptions())
                .as("the text of a parameter whose meaning turned round goes").isEqualTo(Map.of("context", "Lines around."));
        assertThat(read("system/user-tools/u1.json").get("params")).isEqualTo(json.readTree("{\"limit\": 2}"));
        assertThat(migration(settings).migrate()).as("a second run").contains("in 0 session(s), 0 managed agent(s)");
    }

    @Test
    void settings_under_the_new_name_win_over_those_under_the_old_one() {
        FileToolRepository settings = new FileToolRepository(data, json, SCOPE);
        settings.save("read_document", new ToolSettings(null, "Old.", Map.of(), null));
        settings.save("document_read", new ToolSettings(null, "New.", Map.of(), null));

        ToolNamesMigration.settings(settings);

        assertThat(settings.getAllSettings()).containsOnlyKeys("document_read");
        assertThat(settings.getSettings("document_read").description()).isEqualTo("New.");
    }

    @Test
    void the_tools_users_keep_and_the_grants_on_one_tool_take_the_new_names() throws Exception {
        write("system/user-tools/u1.json", """
                {"id": "u1", "userId": "ada", "toolName": "grep_document", "members": {"read_document": {"enabled": false}}}""");
        write("system/user-tools/u2.json", "{\"id\": \"u2\", \"userId\": \"ada\", \"toolName\": \"web_read\"}");
        write("system/namespaces/sales.json", """
                {"id": "sales", "grants": [{"kind": "TOOL", "name": "read_document", "grantees": ["group:sales"]},
                 {"kind": "TOOL", "name": "*_document", "grantees": ["group:sales"]},
                 {"kind": "AGENT", "name": "read_document", "grantees": ["group:sales"]}]}""");

        assertThat(installationMigration().migrate())
                .isEqualTo("Renamed tools and parameters in 1 user tool(s) and the grants of 1 namespace(s)");

        assertThat(read("system/user-tools/u1.json")).isEqualTo(json.readTree("""
                {"id": "u1", "userId": "ada", "toolName": "document_grep", "members": {"document_read": {"enabled": false}}}"""));
        assertThat(read("system/namespaces/sales.json")).isEqualTo(json.readTree("""
                {"id": "sales", "grants": [{"kind": "TOOL", "name": "document_read", "grantees": ["group:sales"]},
                 {"kind": "TOOL", "name": "*_document", "grantees": ["group:sales"]},
                 {"kind": "AGENT", "name": "read_document", "grantees": ["group:sales"]}]}"""));
        assertThat(installationMigration().migrate()).as("a second run")
                .isEqualTo("Renamed tools and parameters in 0 user tool(s) and the grants of 0 namespace(s)");
    }

    @Test
    void where_nothing_is_stored_there_is_nothing_to_do() {
        assertThat(new ToolNamesMigration(StoredDocuments.none(), Optional::empty, json).migrate()).contains("0 session(s)");
        assertThat(new InstallationToolNamesMigration(StoredDocuments.none(), NamespaceDocuments.none()).migrate())
                .contains("0 user tool(s)");
    }

    @Test
    void a_mention_inside_a_longer_name_is_no_mention() {
        ObjectNode text = json.createObjectNode().put("instructions", "my_read_document and read_documents stay.");

        assertThat(ToolRenames.mentions(text, "instructions")).isFalse();
    }
}
