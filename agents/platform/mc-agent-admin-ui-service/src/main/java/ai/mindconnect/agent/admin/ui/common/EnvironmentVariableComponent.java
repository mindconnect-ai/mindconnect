package ai.mindconnect.agent.admin.ui.common;

import ai.mindconnect.agent.ui.shared.DialogPatch;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.namespace.domain.NamespaceDefinition;
import ai.mindconnect.ui.model.UiAction;
import ai.mindconnect.ui.model.UiField;
import ai.mindconnect.ui.model.UiForm;
import ai.mindconnect.ui.model.UiTable;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The variables a {@code ${VAR}} in an LLM config resolves to, of a user or a namespace: a table of
 * names and the form that adds one. Values are secrets and never shown again.
 */
public final class EnvironmentVariableComponent {

    private EnvironmentVariableComponent() {
    }

    /** The id of the variables table of {@code ns} — replaced in place after a variable is added or removed. */
    public static String namespaceTableId(Namespace ns) {
        return "namespace-" + ns.value() + "-environment";
    }

    /**
     * What the placeholders in the namespace's LLM configs resolve to, unless a user set their own.
     *
     * @param namespacesApi where the namespace endpoints live, {@code /{id}/environment} below it
     */
    public static UiTable namespaceTable(NamespaceDefinition ns, String namespacesApi) {
        String id = ns.id().value();
        return table(namespaceTableId(ns.id()), "Variables of " + ns.label(), ns.environment().keySet(),
                namespacesApi + "/" + id + "/environment",
                "Remove this variable? A config that refers to it falls back to the server's value, if there is one.");
    }

    /**
     * A table of variables by name. {@code apiBase} takes {@code /new} (the add dialog) and
     * {@code /{name}} (a DELETE).
     */
    public static UiTable table(String tableId, String title, Collection<String> names, String apiBase,
                                String confirm) {
        UiTable table = UiTable.of(tableId, title).stackOnMobile(true).icon("key-round")
                .column(UiTable.Column.text("name", "Name"))
                .column(UiTable.Column.text("value", "Value"))
                .action(UiAction.secondary(tableId + "-add", "Add variable…").icon("add")
                        .dispatch("GET", apiBase + "/new"))
                .rowAction(UiAction.danger("remove", "Remove").icon("delete")
                        .confirm(confirm)
                        .dispatch("DELETE", apiBase + "/{id}"));
        for (String name : names) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", name);
            row.put("name", name);
            row.put("value", SecretText.MASKED);
            table.row(row);
        }
        return table;
    }

    /**
     * The form that adds (or replaces) one variable; {@code error} keeps it open with the
     * reason. {@code target} is where the form posts, {@code dialogId} the dialog Cancel closes.
     */
    public static UiForm form(String formId, String error, String target, String dialogId) {
        UiForm form = UiForm.of(formId, null)
                .field(UiField.text("name", "Name", null).asEditable().asRequired()
                        .placeholder("e.g. OPENAI_API_KEY")
                        .hint("As a config refers to it: ${OPENAI_API_KEY}. Letters, digits and '_'."))
                .field(UiField.password("value", "Value", null).asEditable().asRequired()
                        .hint("Stored encrypted and never shown again; adding a name that exists replaces its value."))
                .action(UiAction.primary(formId + "-save", "Save").icon("key-round")
                        .dispatch("POST", target, formId))
                .action(UiAction.secondary(formId + "-cancel", "Cancel")
                        .onClick(DialogPatch.close(dialogId)));
        if (error != null) {
            form.error(error);
        }
        return form;
    }
}
