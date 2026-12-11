package ai.mindconnect.agent.admin.ui.route;

import ai.mindconnect.agent.admin.ui.page.NamespacesPage;
import ai.mindconnect.agent.chat.ui.component.ToolPickerComponent.ToolState;
import ai.mindconnect.ui.endpoint.UiRoute;
import ai.mindconnect.ui.model.UiTrigger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The routes the processor writes for the screens' endpoints: the verb and path the screens called before, and a
 * trigger whose URL the route reads back to the values it was built from — a plain id, one that needs encoding,
 * and the table row's id, which stays a placeholder.
 */
class GeneratedRoutesTest {

    @ParameterizedTest
    @ValueSource(strings = {"a1", "a b/c?d&é"})
    void agents(String id) {
        assertCalls(AgentUiServiceRoutes.detail(id, null, null), AgentUiServiceRoutes.DETAIL, "GET", Map.of("id", id));
        assertCalls(AgentUiServiceRoutes.editForm(id), AgentUiServiceRoutes.EDIT_FORM, "GET", Map.of("id", id));
        assertCalls(AgentUiServiceRoutes.update("f", id), AgentUiServiceRoutes.UPDATE, "PUT", Map.of("id", id));
        assertCalls(AgentUiServiceRoutes.copy(id), AgentUiServiceRoutes.COPY, "POST", Map.of("id", id));
        assertCalls(AgentUiServiceRoutes.delete(id), AgentUiServiceRoutes.DELETE, "DELETE", Map.of("id", id));
        assertCalls(AgentUiServiceRoutes.deleteSession(id, id), AgentUiServiceRoutes.DELETE_SESSION, "DELETE",
                Map.of("id", id, "sessionId", id));
        assertThat(AgentUiServiceRoutes.update("f", id).getPayload()).isEqualTo("f");
    }

    @Test
    void agentPaths() {
        assertThat(AgentUiServiceRoutes.list(null).getUrl()).isEqualTo("/admin/api/agents");
        assertThat(AgentUiServiceRoutes.search("f").getUrl()).isEqualTo("/admin/api/agents/search");
        assertThat(AgentUiServiceRoutes.newForm().getUrl()).isEqualTo("/admin/api/agents/new");
        assertThat(AgentUiServiceRoutes.create("f").getMethod()).isEqualTo("POST");
        assertThat(AgentUiServiceRoutes.deleteSessionRow("a1").getUrl()).endsWith("/sessions/" + UiRoute.ROW_ID);
    }

    @ParameterizedTest
    @ValueSource(strings = {"a1", "a b/c?d&é"})
    void agentTools(String id) {
        assertCalls(AgentToolUiServiceRoutes.newToolForm(id), AgentToolUiServiceRoutes.NEW_TOOL_FORM, "GET",
                Map.of("id", id));
        assertCalls(AgentToolUiServiceRoutes.addTool("f", id), AgentToolUiServiceRoutes.ADD_TOOL, "POST",
                Map.of("id", id));
        assertCalls(AgentToolUiServiceRoutes.updateTool("f", id, id), AgentToolUiServiceRoutes.UPDATE_TOOL, "PUT",
                Map.of("id", id, "toolId", id));
        assertCalls(AgentToolTestUiServiceRoutes.runToolTest("f", id, id), AgentToolTestUiServiceRoutes.RUN_TOOL_TEST,
                "POST", Map.of("id", id, "toolId", id));
        assertCalls(AgentToolTestUiServiceRoutes.testToolDialog(id, id), AgentToolTestUiServiceRoutes.TEST_TOOL_DIALOG,
                "GET", Map.of("id", id, "toolId", id));
        assertThat(AgentToolUiServiceRoutes.deleteToolRow(id).getUrl()).endsWith("/tools/" + UiRoute.ROW_ID);
        assertThat(AgentToolUiServiceRoutes.viewToolRow(id).getMethod()).isEqualTo("GET");
        assertCalls(AgentToolPickerUiServiceRoutes.toolPickerDialog(id),
                AgentToolPickerUiServiceRoutes.TOOL_PICKER_DIALOG, "GET", Map.of("id", id));
    }

    /** Tool and group names in the query, odd ones too: blanks, {@code &}, {@code =}, {@code +}, an arrow. */
    @ParameterizedTest
    @ValueSource(strings = {"web_search", "mcp__a b&c=d+e/f?g:h@i!j$k'l(m)n*o,p;q~r", "Data → Memory%"})
    void agentToolPicker(String name) {
        for (ToolState state : ToolState.values()) {
            UiTrigger tool = AgentToolPickerUiServiceRoutes.setTool("a b", name, state);
            assertCalls(tool, AgentToolPickerUiServiceRoutes.SET_TOOL, "POST", Map.of("id", "a b"));
            assertThat(query(tool)).isEqualTo(Map.of("tool", name, "state", state.name()));
            UiTrigger group = AgentToolPickerUiServiceRoutes.setToolGroup("a1", name, state);
            assertThat(query(group)).isEqualTo(Map.of("group", name, "state", state.name()));
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"s1", "a b/c?d&é"})
    void skills(String id) {
        assertCalls(SkillUiServiceRoutes.detail(id), SkillUiServiceRoutes.DETAIL, "GET", Map.of("id", id));
        assertCalls(SkillUiServiceRoutes.update("f", id), SkillUiServiceRoutes.UPDATE, "PUT", Map.of("id", id));
        assertCalls(SkillUiServiceRoutes.delete(id), SkillUiServiceRoutes.DELETE, "DELETE", Map.of("id", id));
        assertThat(SkillUiServiceRoutes.list().getUrl()).isEqualTo("/admin/api/skills");
        assertThat(SkillUiServiceRoutes.create("f").getMethod()).isEqualTo("POST");
    }

    @ParameterizedTest
    @ValueSource(strings = {"v1", "a b/c?d&é"})
    void vectorStores(String name) {
        assertCalls(VectorStoreUiServiceRoutes.detail(name, null, null), VectorStoreUiServiceRoutes.DETAIL, "GET",
                Map.of("name", name));
        assertCalls(VectorStoreUiServiceRoutes.deleteStore(name), VectorStoreUiServiceRoutes.DELETE_STORE, "DELETE",
                Map.of("name", name));
        assertCalls(VectorStoreTemplateUiServiceRoutes.editForm(name), VectorStoreTemplateUiServiceRoutes.EDIT_FORM,
                "GET", Map.of("name", name));
        assertCalls(VectorIndexUiServiceRoutes.editForm(name), VectorIndexUiServiceRoutes.EDIT_FORM, "GET",
                Map.of("name", name));
        assertCalls(StoredFileUiServiceRoutes.usage(name), StoredFileUiServiceRoutes.USAGE, "GET", Map.of("id", name));
        assertThat(VectorStoreUiServiceRoutes.list().getUrl()).isEqualTo("/admin/vector-stores");
        assertThat(VectorStoreUiServiceRoutes.header("stores").getUrl())
                .isEqualTo("/admin/vector-stores/header?tab=stores");
        assertThat(VectorStoreTemplateUiServiceRoutes.save("f").getUrl()).isEqualTo("/admin/vector-stores/templates");
        assertThat(VectorIndexUiServiceRoutes.kindFields("f").getUrl())
                .isEqualTo("/admin/vector-stores/indexes/kind-fields");
        assertThat(StoredFileUiServiceRoutes.deleteRow().getUrl())
                .isEqualTo("/admin/vector-stores/files/" + UiRoute.ROW_ID);
        assertThat(StoredFileContentRoute.trigger(RoutePath.ROW_ID).getUrl())
                .isEqualTo("/admin/vector-stores/files/" + UiRoute.ROW_ID + "/content");
    }

    @ParameterizedTest
    @ValueSource(strings = {"s1", "a b/c?d&é"})
    void sessions(String id) {
        assertCalls(SessionUsageUiServiceRoutes.agentUsage(id), SessionUsageUiServiceRoutes.AGENT_USAGE, "GET",
                Map.of("id", id));
        assertThat(SessionUsageUiServiceRoutes.sessionUsageRow(true).getUrl())
                .isEqualTo("/admin/api/sessions/" + UiRoute.ROW_ID + "/usage?dialog=true");
        assertCalls(SessionUiServiceRoutes.todos(id, false), SessionUiServiceRoutes.TODOS, "GET",
                Map.of("sessionId", id));
        assertThat(ToolCatalogUiServiceRoutes.closeTestDialog().getUrl()).isEqualTo("/admin/api/tools/test-dialog/close");
    }

    @Test
    void theGroupsLieBelowTheNamespaces() {
        assertThat(NamespaceGroupUiServiceRoutes.NEW_GROUP.path()).isEqualTo(NamespacesPage.API + "/{id}/groups/new");
        assertThat(NamespaceGroupUiServiceRoutes.newGroup("acme").getUrl()).isEqualTo(NamespacesPage.API + "/acme/groups/new");
    }

    private static void assertCalls(UiTrigger trigger, UiRoute route, String method, Map<String, String> values) {
        assertThat(trigger.getMethod()).isEqualTo(method).isEqualTo(route.method());
        String url = trigger.getUrl();
        int query = url.indexOf('?');
        assertThat(route.match(query < 0 ? url : url.substring(0, query))).isEqualTo(values);
    }

    private static Map<String, String> query(UiTrigger trigger) {
        String url = trigger.getUrl();
        var values = new java.util.HashMap<String, String>();
        for (String pair : url.substring(url.indexOf('?') + 1).split("&")) {
            int eq = pair.indexOf('=');
            values.put(URLDecoder.decode(pair.substring(0, eq), StandardCharsets.UTF_8),
                    URLDecoder.decode(pair.substring(eq + 1), StandardCharsets.UTF_8));
        }
        return values;
    }
}
