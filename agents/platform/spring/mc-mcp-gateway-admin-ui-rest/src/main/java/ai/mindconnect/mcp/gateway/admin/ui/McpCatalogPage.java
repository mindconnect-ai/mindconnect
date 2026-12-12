package ai.mindconnect.mcp.gateway.admin.ui;

import ai.mindconnect.mcp.gateway.domain.McpCatalogEntry;
import ai.mindconnect.ui.model.UiPage;
import ai.mindconnect.ui.model.UiAction;
import ai.mindconnect.ui.model.UiField;
import ai.mindconnect.ui.model.UiForm;
import ai.mindconnect.ui.model.UiList;
import ai.mindconnect.ui.model.UiNode;
import ai.mindconnect.ui.model.UiStack;

import java.util.List;

/**
 * MCP gateway admin UI: the catalog screen that searches a directory of MCP servers and takes an
 * entry over into the registration form without registering it.
 */
final class McpCatalogPage {

    static final String STACK_ID = "mcp-catalog-stack";
    private static final String FORM_ID = "mcp-catalog-search";

    private final String catalogName;
    private final String query;
    private final List<McpCatalogEntry> results;

    McpCatalogPage(String catalogName, String query, List<McpCatalogEntry> results) {
        this.catalogName = catalogName;
        this.query = query;
        this.results = results;
    }

    UiPage render() {
        return UiPage.of(McpServerListPage.BASE + "/catalog", content());
    }

    private UiNode content() {
        UiForm search = UiForm.of(FORM_ID, null);
        search.field(UiField.text("q", "", query)
                .asEditable()
                .icon("search")
                .placeholder("Search " + catalogName + "…")
                .onChange(McpGatewayRoutes.searchCatalog(FORM_ID)));

        UiList list = UiList.of("mcp-catalog-list", "Catalog — " + catalogName).icon("box");
        list.headerExtra(search);
        list.action(UiAction.secondary("back", "Registered servers").icon("back")
                .onClick(McpGatewayRoutes.list()));

        if (results.isEmpty()) {
            list.item(UiList.Item.of("none", query == null || query.isBlank()
                            ? "Catalog unavailable"
                            : "Nothing matches '" + query + "'")
                    .description(query == null || query.isBlank()
                            ? "The catalog could not be read. It is fetched from the internet; "
                              + "an installation without outbound access registers servers by hand."
                            : "Try a shorter search term."));
            return UiStack.of(STACK_ID).child(list);
        }

        for (McpCatalogEntry entry : results) {
            list.item(UiList.Item.of("cat-" + entry.id(), entry.title())
                    .description(toolCountFirstDescription(entry))
                    .action(UiAction.primary("take-" + entry.id(), "Take over").icon("add")
                            .onClick(McpGatewayRoutes.takeOver(entry.id()))));
        }
        return UiStack.of(STACK_ID).child(list);
    }

    private static String toolCountFirstDescription(McpCatalogEntry entry) {
        StringBuilder text = new StringBuilder();
        if (!entry.toolNames().isEmpty()) {
            text.append(entry.toolNames().size()).append(" tool(s) · ");
        }
        if (!entry.requiredEnv().isEmpty()) {
            text.append("needs ")
                .append(String.join(", ", entry.requiredEnv().stream()
                        .map(McpCatalogEntry.RequiredValue::envName).toList()))
                .append(" · ");
        }
        String description = entry.description() == null ? "" : entry.description().strip();
        if (description.length() > 160) {
            description = description.substring(0, 160) + "…";
        }
        return text.append(description).toString();
    }
}
