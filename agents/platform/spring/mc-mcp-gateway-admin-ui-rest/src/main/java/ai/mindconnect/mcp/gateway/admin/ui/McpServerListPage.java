package ai.mindconnect.mcp.gateway.admin.ui;

import ai.mindconnect.mcp.gateway.port.in.McpGateway;
import ai.mindconnect.mcp.gateway.domain.McpServerAccessDialog;
import ai.mindconnect.mcp.gateway.domain.McpServerRegistration;
import ai.mindconnect.mcp.gateway.domain.McpTarget;
import ai.mindconnect.ui.model.UiPage;
import ai.mindconnect.ui.model.UiAction;
import ai.mindconnect.ui.model.UiList;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * MCP gateway admin UI: the list of registered MCP servers with target, tool count and prefix per
 * row.
 */
final class McpServerListPage {

    static final String BASE = "/mcp-gateway";

    private final List<McpServerRegistration> registrations;
    private final McpGateway gateway;
    private final boolean hasCatalog;
    private final McpServerAccessDialog accessDialogIfServed;

    McpServerListPage(List<McpServerRegistration> registrations, McpGateway gateway, boolean hasCatalog,
                      McpServerAccessDialog accessDialogIfServed) {
        this.registrations = registrations;
        this.gateway = gateway;
        this.hasCatalog = hasCatalog;
        this.accessDialogIfServed = accessDialogIfServed;
    }

    UiPage render() {
        return UiPage.of(BASE, content());
    }

    private UiList content() {
        UiList list = UiList.of("mcp-server-list", "MCP Servers")
                .icon("plug")
                .action(UiAction.primary("create", "Register MCP Server").icon("add")
                        .onClick(McpGatewayRoutes.newServer()));
        if (hasCatalog) {
            list.action(UiAction.secondary("browse", "Browse catalog").icon("box")
                    .onClick(McpGatewayRoutes.catalog()));
        }

        for (McpServerRegistration registration : registrations) {
            UiList.Item item = UiList.Item.of(registration.id().value(), registration.displayName())
                    .description(targetToolsAndPrefix(registration))
                    .href(BASE + "/" + registration.id().value());
            if (accessDialogIfServed != null) {
                item.action(UiAction.secondary("access", "Access").icon("lock").dispatch("GET",
                        accessDialogIfServed.path() + "/" + URLEncoder.encode(registration.displayName(),
                                StandardCharsets.UTF_8).replace("+", "%20")));
            }
            list.item(item.action(UiAction.danger("delete", "Delete").icon("delete")
                    .confirm("Delete MCP server '" + registration.displayName() + "'?")
                    .onClick(McpGatewayRoutes.delete(registration.id().value()))));
        }
        return list;
    }

    private String targetToolsAndPrefix(McpServerRegistration registration) {
        StringBuilder text = new StringBuilder(target(registration.target()));
        if (!registration.enabled()) {
            return text.append(" · disabled").toString();
        }
        int tools = gateway.tools(registration.id()).size();
        text.append(" · ").append(tools == 0 ? "no tools (unreachable?)" : tools + " tool(s)");
        text.append(" · prefix ").append(registration.toolNamePrefix()).append('_');
        return text.toString();
    }

    private static String target(McpTarget target) {
        return switch (target) {
            case McpTarget.Docker docker -> "docker " + docker.image();
            case McpTarget.Process process -> "process " + String.join(" ", process.command());
            case McpTarget.Http http -> "http " + http.url();
        };
    }
}
