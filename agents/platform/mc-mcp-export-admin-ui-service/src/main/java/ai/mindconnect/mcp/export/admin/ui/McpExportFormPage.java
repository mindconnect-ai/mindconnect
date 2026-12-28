package ai.mindconnect.mcp.export.admin.ui;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.TreeSet;

import ai.mindconnect.mcp.export.domain.McpExportWorkspace;
import ai.mindconnect.ui.model.UiAction;
import ai.mindconnect.ui.model.UiField;
import ai.mindconnect.ui.model.UiForm;
import ai.mindconnect.ui.model.UiNode;
import ai.mindconnect.ui.model.UiPage;
import ai.mindconnect.ui.model.UiStack;
import ai.mindconnect.ui.model.UiText;

/**
 * MCP exports admin UI: the form that makes or changes an export. It says in so many words that
 * what is picked runs unasked, since the server asks nobody and the form is where that is decided.
 */
final class McpExportFormPage {

    private static final String FORM_ID = "mcp-export-form";

    private final McpExportDraft draft;
    private final boolean isNew;
    private final List<String> toolNames;
    private final String error;

    /**
     * @param toolNames the tools of the runtime, to pick from
     * @param error     why the form was rejected; {@code null} for a form shown first
     */
    McpExportFormPage(McpExportDraft draft, boolean isNew, List<String> toolNames, String error) {
        this.draft = draft;
        this.isNew = isNew;
        this.toolNames = toolNames;
        this.error = error;
    }

    UiPage render() {
        return UiPage.of(McpExportListPage.BASE + (isNew ? "/new" : "/" + draft.name()), content());
    }

    private UiNode content() {
        UiForm form = UiForm.of(FORM_ID, isNew ? "New MCP Export" : "MCP Export " + draft.name());

        UiField name = UiField.text("name", "Name", draft.name())
                .hint(isNew
                        ? "Part of the address: a client connects to " + McpExportListPage.ENDPOINT + "<name>. "
                                + "Lower-case letters, digits, '-' or '_'. It cannot change later."
                        : "A client connects to " + McpExportListPage.ENDPOINT + draft.name()
                                + " with a bearer token. Fixed: clients are configured with it.");
        form.field(isNew ? name.asEditable().asRequired() : name);

        form.field(UiField.text("description", "Description", draft.description())
                .asEditable()
                .hint("What this export is for."));

        form.field(UiField.multiselect("tools", "Tools", draft.tools(), toolOptions())
                .asCheckboxes().asEditable()
                .hint("Every tool picked here runs without a question from this server, for every client of "
                        + "every user who may use it: the client alone asks its user. A tool a permission "
                        + "rule denies or makes ask is not offered although it is picked."));

        form.field(UiField.select("workspace", "Workspace", draft.workspace(), workspaceOptions())
                .asEditable()
                .hint("Where the tools work on disk: nowhere, in a directory of each user's own that stays "
                        + "between calls, or in one directory all users of the export share. A tool that works "
                        + "in a directory, as the file tools and bash do, needs one of the two."));

        form.action(UiAction.primary("save", "Save").icon("save")
                        .onClick(isNew ? McpExportRoutes.save(FORM_ID) : McpExportRoutes.saveExport(FORM_ID, draft.name())))
                .action(UiAction.secondary("back", "All MCP exports").icon("back").onClick(McpExportRoutes.list()));

        UiStack stack = UiStack.of(FORM_ID + "-stack").child(form);
        if (error != null) {
            stack.child(UiStack.of(FORM_ID + "-error")
                    .<UiStack>withCssClass("llm-test-result llm-test-result--err")
                    .child(UiText.of(FORM_ID + "-error-text", "✗ " + error).<UiText>withCssClass("llm-test-meta")));
        }
        return stack;
    }

    /** The runtime's tools and, so that none drops out of the form unseen, what the export names beyond them. */
    private List<UiField.Option> toolOptions() {
        TreeSet<String> names = new TreeSet<>(toolNames);
        names.addAll(draft.tools());
        List<UiField.Option> options = new ArrayList<>();
        names.forEach(tool -> options.add(UiField.Option.of(tool, tool)));
        return options;
    }

    private static List<UiField.Option> workspaceOptions() {
        return Arrays.stream(McpExportWorkspace.values())
                .map(workspace -> UiField.Option.of(workspace.name(), McpExportListPage.workspaceLabel(workspace)))
                .toList();
    }
}
