package ai.mindconnect.mcp.gateway.admin.ui;

import ai.mindconnect.mcp.gateway.domain.McpCatalogEntry;
import ai.mindconnect.mcp.gateway.domain.McpDiscovery;
import ai.mindconnect.mcp.gateway.domain.McpProbeResult;
import ai.mindconnect.mcp.gateway.domain.McpTool;
import ai.mindconnect.ui.model.UiPage;
import ai.mindconnect.ui.model.UiAction;
import ai.mindconnect.ui.model.UiField;
import ai.mindconnect.ui.model.UiForm;
import ai.mindconnect.ui.model.UiNode;
import ai.mindconnect.ui.model.UiStack;
import ai.mindconnect.ui.model.UiText;

/**
 * MCP gateway admin UI: the form that registers or edits an MCP server, with the result of "Test
 * connection" and the tools it is known to offer.
 */
final class McpServerFormPage {

    private static final String FORM_ID = "mcp-server-form";

    static final String PROBE_REPLACES_IN_PLACE_ID = FORM_ID + "-stack";

    private final McpServerDraft draft;
    private final boolean isNew;
    private final McpProbeResult probe;
    private final String error;
    private final McpCatalogEntry prefilledFromCatalogEntry;
    private final McpDiscovery discoveryOfSavedServer;

    McpServerFormPage(McpServerDraft draft, boolean isNew,
                      McpProbeResult probe, String error, McpCatalogEntry prefilledFromCatalogEntry, McpTargetForm mcpTargetForm) {
        this(draft, isNew, probe, error, prefilledFromCatalogEntry, null, mcpTargetForm);
    }

    McpServerFormPage(McpServerDraft draft, boolean isNew,
                      McpProbeResult probe, String error, McpCatalogEntry prefilledFromCatalogEntry,
                      McpDiscovery discoveryOfSavedServer, McpTargetForm mcpTargetForm) {
        this.draft = draft == null ? McpServerDraft.empty(mcpTargetForm) : draft;
        this.isNew = isNew;
        this.probe = probe;
        this.error = error;
        this.prefilledFromCatalogEntry = prefilledFromCatalogEntry;
        this.discoveryOfSavedServer = discoveryOfSavedServer;
    }

    String title() {
        return isNew ? "Register MCP Server" : "MCP Server " + draft.id();
    }

    UiPage render() {
        return UiPage.of(McpServerListPage.BASE + (isNew ? "/new" : "/" + draft.id()), content());
    }

    private UiNode content() {
        UiForm form = UiForm.of(FORM_ID, title());

        UiField id = UiField.text("id", "Id", draft.id())
                .hint("Lower-case letters, digits, '.', '_' or '-', starting with a letter or digit. "
                        + "Names the registration file and cannot change later.");
        form.field(isNew ? id.asEditable().asRequired() : id);

        form.field(UiField.text("displayName", "Display name", draft.displayName())
                .asEditable()
                .hint("Shown in this list. Defaults to the id."));

        form.field(UiField.text("description", "Description", draft.description())
                .asEditable()
                .hint("What this server is for."));

        UiField prefixFixedAfterCreation = UiField.text("toolNamePrefix", "Tool name prefix", draft.toolNamePrefix())
                .hint(isNew
                        ? "Prefix of every tool this server contributes: 'gmail' makes its "
                                + "search_emails appear as gmail_search_emails. Letters, digits, "
                                + "'_' or '-'. Choose it now — it cannot change later."
                        : "Fixed after creation: agents bind the tool names it produces, and "
                                + "renaming it would take their bindings and this server's tool "
                                + "settings with it. Register a new server to use a different one.");
        form.field(isNew ? prefixFixedAfterCreation.asEditable().asRequired() : prefixFixedAfterCreation);

        form.field(UiField.bool("enabled", "Enabled", draft.enabled())
                .asEditable()
                .hint("A disabled server keeps its registration but contributes no tools."));

        form.field(UiField.textarea("target", "Target (JSON)", draft.targetJson())
                .asEditable().asRequired()
                .hint("""
                        How to reach the server — one of three shapes:
                        {"type":"http","url":"https://mcp.example.com/mcp","headers":{"Authorization":"Bearer …"}}
                        {"type":"docker","image":"…","mounts":[{"hostPath":"~/x","containerPath":"/x"}],"env":{}}
                        {"type":"process","command":["npx","-y","…"],"env":{}}
                        A remote server needs https unless it runs on this machine.
                        docker and process start only where this installation allows them.
                        A value in "env" or "headers" is stored and sent as entered. ${NAME} is
                        reserved for variables of the signed-in user, which do not exist yet —
                        a registration that uses one cannot start."""));

        form.action(UiAction.secondary("probe", "Test connection").icon("flash")
                        .onClick(isNew ? McpGatewayRoutes.probe(FORM_ID) : McpGatewayRoutes.probeServer(FORM_ID, draft.id())))
                .action(UiAction.primary("save", "Save").icon("save")
                        .onClick(isNew ? McpGatewayRoutes.save(FORM_ID) : McpGatewayRoutes.saveServer(FORM_ID, draft.id())))
                .action(UiAction.secondary("back", "All MCP servers").icon("back")
                        .onClick(McpGatewayRoutes.list()));

        UiStack stack = UiStack.of(PROBE_REPLACES_IN_PLACE_ID);
        if (prefilledFromCatalogEntry != null) {
            stack.child(catalogNote());
        }
        stack.child(form);
        if (error != null) {
            stack.child(message(FORM_ID + "-error", "✗ " + error, false));
        }
        if (probe != null) {
            stack.child(probeResult());
        }
        if (discoveryOfSavedServer != null) {
            stack.child(knownTools());
        }
        return stack;
    }

    private UiNode catalogNote() {
        StringBuilder text = new StringBuilder("From the catalog: ")
                .append(prefilledFromCatalogEntry.title());
        if (prefilledFromCatalogEntry.sourceUrl() != null) {
            text.append("  ·  source: ").append(prefilledFromCatalogEntry.sourceUrl());
        }
        if (!prefilledFromCatalogEntry.toolNames().isEmpty()) {
            text.append("\nOffers ").append(prefilledFromCatalogEntry.toolNames().size()).append(" tool(s): ")
                .append(String.join(", ", prefilledFromCatalogEntry.toolNames().subList(0,
                        Math.min(8, prefilledFromCatalogEntry.toolNames().size()))));
            if (prefilledFromCatalogEntry.toolNames().size() > 8) {
                text.append(", …");
            }
        }
        for (McpCatalogEntry.RequiredValue value : prefilledFromCatalogEntry.requiredEnv()) {
            text.append("\nNeeds ").append(value.envName());
            if (value.description() != null) {
                text.append(" — ").append(value.description());
            }
        }
        if (!prefilledFromCatalogEntry.requiredEnv().isEmpty()) {
            text.append("\nReplace each ${NAME} in the target with the value itself: variables are not "
                    + "resolved yet, so a server that still uses one is refused at Test connection.");
        }
        text.append("\nNothing has been contacted yet. Saving this runs the image on this machine.");
        return UiStack.of(FORM_ID + "-origin")
                .<UiStack>withCssClass("llm-test-result")
                .child(UiText.of(FORM_ID + "-origin-text", text.toString())
                        .<UiText>withCssClass("llm-test-body"));
    }

    private UiNode knownTools() {
        StringBuilder text = new StringBuilder();
        if (discoveryOfSavedServer.fetchedAt() == null) {
            text.append("Not read yet. The tools appear once an agent uses this server, "
                    + "or right away if you read them now.");
        } else {
            text.append(discoveryOfSavedServer.tools().size()).append(" tool(s), read ")
                .append(roughAge(discoveryOfSavedServer.fetchedAt()));
            for (McpTool tool : discoveryOfSavedServer.tools()) {
                text.append('\n').append(draftPrefix()).append('_').append(tool.name());
                if (tool.description() != null && !tool.description().isBlank()) {
                    String line = tool.description().strip();
                    int newline = line.indexOf('\n');
                    if (newline > 0) line = line.substring(0, newline);
                    if (line.length() > 110) line = line.substring(0, 110) + "…";
                    text.append(" — ").append(line);
                }
            }
        }

        UiForm form = UiForm.of(FORM_ID + "-known", "Known tools");
        form.field(UiField.textarea("knownTools", null, text.toString())
                .hint("Names as the agent sees them: the prefix above plus the server's own name."));
        form.action(UiAction.secondary("reread", "Re-read tools").icon("refresh")
                .onClick(McpGatewayRoutes.refresh(draft.id())));
        return form;
    }

    private static String roughAge(java.time.Instant when) {
        java.time.Duration since = java.time.Duration.between(when, java.time.Instant.now());
        if (since.toMinutes() < 1) return "just now";
        if (since.toHours() < 1) return since.toMinutes() + " min ago";
        if (since.toDays() < 1) return since.toHours() + " hour(s) ago";
        return since.toDays() + " day(s) ago";
    }

    private UiNode probeResult() {
        String head = (probe.ok() ? "✓ " : "✗ ") + probe.message() + " · " + probe.durationMs() + " ms";
        UiStack stack = UiStack.of(FORM_ID + "-probe")
                .<UiStack>withCssClass(probe.ok() ? "llm-test-result llm-test-result--ok"
                        : "llm-test-result llm-test-result--err");
        stack.child(UiText.of(FORM_ID + "-probe-head", head).<UiText>withCssClass("llm-test-meta"));
        if (!probe.tools().isEmpty()) {
            StringBuilder names = new StringBuilder();
            for (McpTool tool : probe.tools()) {
                if (names.length() > 0) names.append('\n');
                names.append(draftPrefix()).append('_').append(tool.name())
                        .append(" — ").append(tool.description() == null ? "" : tool.description());
            }
            stack.child(UiText.of(FORM_ID + "-probe-tools", names.toString())
                    .<UiText>withCssClass("llm-test-body"));
        }
        return stack;
    }

    private String draftPrefix() {
        return draft.toolNamePrefix() == null || draft.toolNamePrefix().isBlank()
                ? "?" : draft.toolNamePrefix();
    }

    private static UiNode message(String id, String text, boolean ok) {
        return UiStack.of(id)
                .<UiStack>withCssClass(ok ? "llm-test-result llm-test-result--ok"
                        : "llm-test-result llm-test-result--err")
                .child(UiText.of(id + "-text", text).<UiText>withCssClass("llm-test-meta"));
    }
}
