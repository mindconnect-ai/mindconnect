package ai.mindconnect.agent.admin.ui.route;

import ai.mindconnect.agent.admin.ui.namespace.NamespaceListPage;
import ai.mindconnect.agent.ui.shared.ToolPickerComponent.ToolState;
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
        assertCalls(AgentRoutes.detail(id, null, null), AgentRoutes.DETAIL, "GET", Map.of("id", id));
        assertCalls(AgentRoutes.editForm(id), AgentRoutes.EDIT_FORM, "GET", Map.of("id", id));
        assertCalls(AgentRoutes.update("f", id), AgentRoutes.UPDATE, "PUT", Map.of("id", id));
        assertCalls(AgentRoutes.copy(id), AgentRoutes.COPY, "POST", Map.of("id", id));
        assertCalls(AgentRoutes.delete(id), AgentRoutes.DELETE, "DELETE", Map.of("id", id));
        assertCalls(AgentRoutes.deleteSession(id, id), AgentRoutes.DELETE_SESSION, "DELETE",
                Map.of("id", id, "sessionId", id));
        assertThat(AgentRoutes.update("f", id).getPayload()).isEqualTo("f");
    }

    @Test
    void agentPaths() {
        assertThat(AgentRoutes.list(null).getUrl()).isEqualTo("/admin/api/agents");
        assertThat(AgentRoutes.search("f").getUrl()).isEqualTo("/admin/api/agents/search");
        assertThat(AgentRoutes.newForm().getUrl()).isEqualTo("/admin/api/agents/new");
        assertThat(AgentRoutes.create("f").getMethod()).isEqualTo("POST");
        assertThat(AgentRoutes.deleteSessionRow("a1").getUrl()).endsWith("/sessions/" + UiRoute.ROW_ID);
    }

    @ParameterizedTest
    @ValueSource(strings = {"a1", "a b/c?d&é"})
    void agentTools(String id) {
        assertCalls(AgentToolRoutes.newToolForm(id), AgentToolRoutes.NEW_TOOL_FORM, "GET",
                Map.of("id", id));
        assertCalls(AgentToolRoutes.addTool("f", id), AgentToolRoutes.ADD_TOOL, "POST",
                Map.of("id", id));
        assertCalls(AgentToolRoutes.updateTool("f", id, id), AgentToolRoutes.UPDATE_TOOL, "PUT",
                Map.of("id", id, "toolId", id));
        assertCalls(AgentToolTestRoutes.runToolTest("f", id, id), AgentToolTestRoutes.RUN_TOOL_TEST,
                "POST", Map.of("id", id, "toolId", id));
        assertCalls(AgentToolTestRoutes.testToolDialog(id, id), AgentToolTestRoutes.TEST_TOOL_DIALOG,
                "GET", Map.of("id", id, "toolId", id));
        assertThat(AgentToolRoutes.deleteToolRow(id).getUrl()).endsWith("/tools/" + UiRoute.ROW_ID);
        assertThat(AgentToolRoutes.viewToolRow(id).getMethod()).isEqualTo("GET");
        assertCalls(AgentToolPickerRoutes.toolPickerDialog(id),
                AgentToolPickerRoutes.TOOL_PICKER_DIALOG, "GET", Map.of("id", id));
    }

    /** Tool and group names in the query, odd ones too: blanks, {@code &}, {@code =}, {@code +}, an arrow. */
    @ParameterizedTest
    @ValueSource(strings = {"web_search", "mcp__a b&c=d+e/f?g:h@i!j$k'l(m)n*o,p;q~r", "Data → Memory%"})
    void agentToolPicker(String name) {
        for (ToolState state : ToolState.values()) {
            UiTrigger tool = AgentToolPickerRoutes.setTool("a b", name, state);
            assertCalls(tool, AgentToolPickerRoutes.SET_TOOL, "POST", Map.of("id", "a b"));
            assertThat(query(tool)).isEqualTo(Map.of("tool", name, "state", state.name()));
            UiTrigger group = AgentToolPickerRoutes.setToolGroup("a1", name, state);
            assertThat(query(group)).isEqualTo(Map.of("group", name, "state", state.name()));
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"s1", "a b/c?d&é"})
    void skills(String id) {
        assertCalls(SkillRoutes.detail(id), SkillRoutes.DETAIL, "GET", Map.of("id", id));
        assertCalls(SkillRoutes.update("f", id), SkillRoutes.UPDATE, "PUT", Map.of("id", id));
        assertCalls(SkillRoutes.delete(id), SkillRoutes.DELETE, "DELETE", Map.of("id", id));
        assertThat(SkillRoutes.list().getUrl()).isEqualTo("/admin/api/skills");
        assertThat(SkillRoutes.create("f").getMethod()).isEqualTo("POST");
    }

    @ParameterizedTest
    @ValueSource(strings = {"v1", "a b/c?d&é"})
    void vectorStores(String name) {
        assertCalls(VectorStoreRoutes.detail(name, null, null), VectorStoreRoutes.DETAIL, "GET",
                Map.of("name", name));
        assertCalls(VectorStoreRoutes.deleteStore(name), VectorStoreRoutes.DELETE_STORE, "DELETE",
                Map.of("name", name));
        assertCalls(VectorStoreTemplateRoutes.editForm(name), VectorStoreTemplateRoutes.EDIT_FORM,
                "GET", Map.of("name", name));
        assertCalls(VectorIndexRoutes.editForm(name), VectorIndexRoutes.EDIT_FORM, "GET",
                Map.of("name", name));
        assertCalls(StoredFileRoutes.usage(name), StoredFileRoutes.USAGE, "GET", Map.of("id", name));
        assertThat(VectorStoreRoutes.list().getUrl()).isEqualTo("/admin/vector-stores");
        assertThat(VectorStoreRoutes.header("stores").getUrl())
                .isEqualTo("/admin/vector-stores/header?tab=stores");
        assertThat(VectorStoreTemplateRoutes.save("f").getUrl()).isEqualTo("/admin/vector-stores/templates");
        assertThat(VectorIndexRoutes.kindFields("f").getUrl())
                .isEqualTo("/admin/vector-stores/indexes/kind-fields");
        assertThat(StoredFileRoutes.deleteRow().getUrl())
                .isEqualTo("/admin/vector-stores/files/" + UiRoute.ROW_ID);
        assertThat(StoredFileRoutes.DOWNLOAD.url(UiRoute.ROW_ID))
                .isEqualTo("/admin/vector-stores/files/" + UiRoute.ROW_ID + "/content");
        assertCalls(SkillRoutes.markdown(name), SkillRoutes.MARKDOWN, "GET", Map.of("id", name));
        assertCalls(SessionFileRoutes.content(name, "/r", "a/b", true), SessionFileRoutes.CONTENT, "GET",
                Map.of("sessionId", name));
    }

    @ParameterizedTest
    @ValueSource(strings = {"s1", "a b/c?d&é"})
    void sessions(String id) {
        assertCalls(SessionUsageRoutes.agentUsage(id), SessionUsageRoutes.AGENT_USAGE, "GET",
                Map.of("id", id));
        assertThat(SessionUsageRoutes.sessionUsageRow(true).getUrl())
                .isEqualTo("/admin/api/sessions/" + UiRoute.ROW_ID + "/usage?dialog=true");
        assertCalls(SessionRoutes.todos(id, false), SessionRoutes.TODOS, "GET",
                Map.of("sessionId", id));
        assertCalls(SessionRoutes.memory(id, 3, false), SessionRoutes.MEMORY, "GET",
                Map.of("sessionId", id));
        assertCalls(SessionRoutes.compressMemory(id), SessionRoutes.COMPRESS_MEMORY, "POST",
                Map.of("sessionId", id));
        assertCalls(SessionTraceRoutes.trace(id, id), SessionTraceRoutes.TRACE, "GET",
                Map.of("sessionId", id, "traceId", id));
        assertCalls(SessionTraceRoutes.searchTraces("f", id), SessionTraceRoutes.SEARCH_TRACES, "POST",
                Map.of("sessionId", id));
        assertThat(SessionTraceRoutes.traceRow("s1").getUrl())
                .isEqualTo("/admin/api/sessions/s1/traces/" + UiRoute.ROW_ID);
        assertThat(SessionTraceRoutes.TRACES_TABLE.path()).isEqualTo("/admin/api/sessions/{sessionId}/traces/table");
        assertThat(ToolCatalogRoutes.closeTestDialog().getUrl()).isEqualTo("/admin/api/tools/test-dialog/close");
    }

    @Test
    void theGroupsLieBelowTheNamespaces() {
        assertThat(NamespaceGroupRoutes.NEW_GROUP.path()).isEqualTo(NamespaceListPage.API + "/{id}/groups/new");
        assertThat(NamespaceGroupRoutes.newGroup("acme").getUrl()).isEqualTo(NamespaceListPage.API + "/acme/groups/new");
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
