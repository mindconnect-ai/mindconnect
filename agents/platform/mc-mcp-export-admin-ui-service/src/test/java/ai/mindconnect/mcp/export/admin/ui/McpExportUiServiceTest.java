package ai.mindconnect.mcp.export.admin.ui;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.mcp.export.domain.McpExportDefinition;
import ai.mindconnect.mcp.export.domain.McpExportWorkspace;
import ai.mindconnect.mcp.export.port.in.McpExportAdmin;

/** The screen makes, changes and deletes exports through the admin port, and shows a refused form again. */
class McpExportUiServiceTest {

    /** The exports by name, with nothing asked of anybody. */
    private static final class StoredExports implements McpExportAdmin {

        private final Map<String, McpExportDefinition> byName = new LinkedHashMap<>();

        @Override
        public List<McpExportDefinition> all() {
            return byName.values().stream().sorted(Comparator.comparing(McpExportDefinition::name)).toList();
        }

        @Override
        public Optional<McpExportDefinition> find(String name) {
            return Optional.ofNullable(byName.get(name));
        }

        @Override
        public void save(McpExportDefinition export) {
            byName.put(export.name(), export);
        }

        @Override
        public void delete(String name) {
            byName.remove(name);
        }
    }

    private final StoredExports exports = new StoredExports();
    private final McpExportUiService screen = new McpExportUiService(exports, () -> Set.of("echo", "read", "write"));

    private static String json(Object page) {
        try {
            return new ObjectMapper().writeValueAsString(page);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    private static Map<String, Object> form(String name, List<String> tools, String workspace) {
        return Map.of("name", name, "description", "Office tools.", "tools", tools, "workspace", workspace);
    }

    @Test
    void a_saved_form_is_an_export_and_stands_in_the_list_with_its_address() {
        String list = json(screen.save(form("office", List.of("echo", "read"), "PER_USER")));

        assertThat(exports.find("office")).contains(new McpExportDefinition("office", "Office tools.",
                List.of(ToolBinding.of("echo"), ToolBinding.of("read")), McpExportWorkspace.PER_USER));
        assertThat(list).contains("/api/mcp/office").contains("2 tool(s)").contains("workspace per user");
    }

    @Test
    void the_name_of_the_empty_forms_address_is_refused_since_its_export_could_not_be_opened() {
        String page = json(screen.save(form("new", List.of("echo"), "NONE")));

        assertThat(exports.all()).isEmpty();
        assertThat(page).contains("New MCP Export").contains("choose another name");
    }

    @Test
    void a_name_no_export_can_have_shows_the_form_again_as_it_was_sent_and_saves_nothing() {
        String page = json(screen.save(form("My Office", List.of("echo"), "NONE")));

        assertThat(exports.all()).isEmpty();
        assertThat(page).contains("New MCP Export").contains("My Office").contains("✗");
    }

    @Test
    void the_form_offers_the_runtimes_tools_and_keeps_one_the_export_names_that_is_gone() {
        exports.save(new McpExportDefinition("office", "", List.of(ToolBinding.of("retired")), McpExportWorkspace.NONE));

        String page = json(screen.edit("office"));

        assertThat(page).contains("\"echo\"").contains("\"read\"").contains("\"write\"").contains("\"retired\"");
    }

    @Test
    void saving_the_form_keeps_what_a_stored_binding_says_beyond_its_name() {
        ToolBinding say = ToolBinding.of("say").forTool("echo");
        exports.save(new McpExportDefinition("office", "", List.of(say), McpExportWorkspace.NONE));

        screen.saveExport("office", Map.of("description", "", "tools", List.of("say", "read"), "workspace", "NONE"));

        assertThat(exports.find("office").orElseThrow().tools()).containsExactly(say, ToolBinding.of("read"));
    }

    @Test
    void a_form_with_fields_left_empty_is_an_export_without_tools_and_workspace() {
        screen.save(Map.of("name", "office"));

        assertThat(exports.find("office"))
                .contains(new McpExportDefinition("office", "", List.of(), McpExportWorkspace.NONE));
    }

    @Test
    void a_new_export_does_not_replace_one_of_its_name() {
        McpExportDefinition stored = new McpExportDefinition("office", "", List.of(), McpExportWorkspace.NONE);
        exports.save(stored);

        String page = json(screen.save(form("office", List.of("echo"), "NONE")));

        assertThat(exports.find("office")).contains(stored);
        assertThat(page).contains("is there already");
    }

    @Test
    void a_deleted_export_is_gone_from_the_list() {
        exports.save(new McpExportDefinition("office", "", List.of(), McpExportWorkspace.NONE));

        String list = json(screen.delete("office"));

        assertThat(exports.all()).isEmpty();
        assertThat(list).contains("No exports yet");
    }
}
