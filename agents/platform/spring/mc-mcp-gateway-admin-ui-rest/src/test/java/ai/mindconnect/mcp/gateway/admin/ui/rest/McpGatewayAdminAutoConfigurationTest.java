package ai.mindconnect.mcp.gateway.admin.ui.rest;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** The MCP gateway admin UI opens the access dialog the admin UI serves. */
class McpGatewayAdminAutoConfigurationTest {

    @Test
    void the_mcp_screens_open_the_admin_uis_access_dialog_of_an_mcp_server() {
        assertThat(McpGatewayAdminAutoConfiguration.ACCESS_DIALOG.path()).isEqualTo("/admin/access/mcp-servers");
    }
}
