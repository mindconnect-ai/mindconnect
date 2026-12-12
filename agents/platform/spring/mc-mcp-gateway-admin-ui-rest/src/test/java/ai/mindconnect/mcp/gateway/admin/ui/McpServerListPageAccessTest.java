package ai.mindconnect.mcp.gateway.admin.ui;

import ai.mindconnect.mcp.gateway.domain.McpCaller;
import ai.mindconnect.mcp.gateway.domain.McpResult;
import ai.mindconnect.mcp.gateway.domain.McpServerAccessDialog;
import ai.mindconnect.mcp.gateway.domain.McpServerId;
import ai.mindconnect.mcp.gateway.domain.McpServerInfo;
import ai.mindconnect.mcp.gateway.domain.McpServerRegistration;
import ai.mindconnect.mcp.gateway.domain.McpTarget;
import ai.mindconnect.mcp.gateway.domain.McpTool;
import ai.mindconnect.mcp.gateway.port.in.McpGateway;
import ai.mindconnect.ui.model.UiAction;
import ai.mindconnect.ui.model.UiList;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * A row offers the access dialog where the host serves one, opened for the server's display name — the name
 * its tools' grants are checked against — and offers nothing where there is none.
 */
class McpServerListPageAccessTest {

    private static final McpServerRegistration GITHUB = new McpServerRegistration(McpServerId.of("github"),
            "GitHub Tools", null, true, "github", new McpTarget.Process(List.of("/bin/echo"), Map.of()), null);

    private static List<UiAction> rowActions(McpServerAccessDialog dialog) {
        UiList list = (UiList) new McpServerListPage(List.of(GITHUB), new SilentGateway(), false, dialog).render().getNode();
        return list.getItems().getFirst().getActions();
    }

    private static String json(Object value) {
        try {
            return new ObjectMapper().writeValueAsString(value);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    @Test
    void with_the_dialog_served_a_row_opens_it_for_the_display_name() {
        List<UiAction> actions = rowActions(new McpServerAccessDialog("/admin/api/access/mcp-servers"));

        assertThat(actions).filteredOn(a -> "access".equals(a.getId())).singleElement().satisfies(access -> {
            assertThat(access.getLabel()).isEqualTo("Access");
            assertThat(access.getIcon()).isEqualTo("lock");
            assertThat(json(access.getOnClick())).contains("\"GET\"")
                    .contains("\"/admin/api/access/mcp-servers/GitHub%20Tools\"");
        });
    }

    @Test
    void the_display_name_is_one_path_segment_however_it_is_spelt() {
        McpServerRegistration named = new McpServerRegistration(McpServerId.of("team"), "Team/Ü Tools", null, true,
                "team", new McpTarget.Process(List.of("/bin/echo"), Map.of()), null);
        UiList list = (UiList) new McpServerListPage(List.of(named), new SilentGateway(), false,
                new McpServerAccessDialog("/admin/api/access/mcp-servers")).render().getNode();

        assertThat(json(list)).contains("\"/admin/api/access/mcp-servers/Team%2F%C3%9C%20Tools\"");
    }

    @Test
    void without_the_dialog_a_row_offers_no_access_button() {
        assertThat(rowActions(null)).extracting(UiAction::getId).containsExactly("delete");
    }

    private static final class SilentGateway implements McpGateway {
        @Override public List<McpServerInfo> servers() { return List.of(); }
        @Override public List<McpTool> tools(McpServerId server) { return List.of(); }
        @Override public McpResult call(McpCaller caller, McpServerId server, String toolName,
                                        Map<String, Object> arguments) {
            throw new UnsupportedOperationException();
        }
        @Override public void release(McpCaller caller) { }
        @Override public long catalogVersion() { return 0L; }
    }
}
