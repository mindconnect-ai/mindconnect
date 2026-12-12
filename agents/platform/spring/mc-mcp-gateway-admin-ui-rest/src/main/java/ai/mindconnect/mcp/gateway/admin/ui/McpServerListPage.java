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
 * The registered MCP servers, one row each: what it is, how it is reached,
 * and how many tools it currently offers — the number is the honest health
 * indicator, because it is what the agents actually see. Where the host serves
 * the access dialog, each row opens it for the server.
 */
final class McpServerListPage {

    static final String BASE = "/mcp-gateway";

    private final List<McpServerRegistration> registrations;
    private final McpGateway gateway;
    private final boolean hasCatalog;
    /** Null when the host serves no access dialog. */
    private final McpServerAccessDialog accessDialog;

    McpServerListPage(List<McpServerRegistration> registrations, McpGateway gateway, boolean hasCatalog,
                      McpServerAccessDialog accessDialog) {
        this.registrations = registrations;
        this.gateway = gateway;
        this.hasCatalog = hasCatalog;
        this.accessDialog = accessDialog;
    }

    UiPage render() {
        return UiPage.of(BASE, content());
    }

    private UiList content() {
        UiList list = UiList.of("mcp-server-list", "MCP Servers")
                .icon("plug")
                .action(UiAction.primary("create", "Register MCP Server").icon("add")
                        .dispatch("GET", BASE + "/api/new"));
        if (hasCatalog) {
            list.action(UiAction.secondary("browse", "Browse catalog").icon("box")
                    .dispatch("GET", BASE + "/api/catalog"));
        }

        for (McpServerRegistration registration : registrations) {
            UiList.Item item = UiList.Item.of(registration.id().value(), registration.displayName())
                    .description(describe(registration))
                    .href(BASE + "/" + registration.id().value());
            if (accessDialog != null) {
                // By the display name: the name the tool check asks the grants about.
                item.action(UiAction.secondary("access", "Access").icon("lock").dispatch("GET",
                        accessDialog.path() + "/" + URLEncoder.encode(registration.displayName(),
                                StandardCharsets.UTF_8).replace("+", "%20")));
            }
            list.item(item.action(UiAction.danger("delete", "Delete").icon("delete")
                    .confirm("Delete MCP server '" + registration.displayName() + "'?")
                    .dispatch("DELETE", BASE + "/api/" + registration.id().value())));
        }
        return list;
    }

    /** "docker mcp/gmail:latest · 14 tool(s) · prefix gmail_" — or why not. */
    private String describe(McpServerRegistration registration) {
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
