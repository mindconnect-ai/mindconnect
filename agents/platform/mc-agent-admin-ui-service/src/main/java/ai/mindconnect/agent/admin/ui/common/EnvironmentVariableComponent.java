package ai.mindconnect.agent.admin.ui.common;

import ai.mindconnect.agent.ui.shared.DialogPatch;
import ai.mindconnect.agent.ui.shared.FormBody;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.namespace.domain.NamespaceDefinition;
import ai.mindconnect.ui.model.UiAction;
import ai.mindconnect.ui.model.UiField;
import ai.mindconnect.ui.model.UiForm;
import ai.mindconnect.ui.model.UiNode;
import ai.mindconnect.ui.model.UiPatch;
import ai.mindconnect.ui.model.UiTable;
import ai.mindconnect.ui.model.UiToast;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Variables of a user (profile) or a namespace (namespaces screen): the table of names, the add dialog and the
 * patches after a save or removal. Values are secrets and never shown again.
 */
public final class EnvironmentVariableComponent {

    private EnvironmentVariableComponent() {
    }

    public static String namespaceTableId(Namespace ns) {
        return "namespace-" + ns.value() + "-environment";
    }

    public static UiTable namespaceTable(NamespaceDefinition ns, String namespacesApi) {
        String id = ns.id().value();
        return table(namespaceTableId(ns.id()), "Variables of " + ns.label(), ns.environment().keySet(),
                namespacesApi + "/" + id + "/environment",
                "Remove this variable? A config that refers to it falls back to the server's value, if there is one.");
    }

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

    public static UiPatch addDialog(String dialogId, String formId, String title, String target, String error) {
        return DialogPatch.open(dialogId, title, form(formId, error, target, dialogId));
    }

    public static String submittedName(FormBody body) {
        String name = body.str("name");
        return name == null ? null : name.strip();
    }

    public static UiPatch saved(String dialogId, String tableId, UiNode table, String effect) {
        return UiPatch.of()
                .patch(UiPatch.Operation.remove(dialogId))
                .patch(UiPatch.Operation.replace(tableId, table))
                .toast(UiToast.success(effect).title("Variable saved"));
    }

    public static UiPatch removed(String tableId, UiNode table, String effect) {
        return UiPatch.of()
                .patch(UiPatch.Operation.replace(tableId, table))
                .toast(UiToast.success(effect).title("Variable removed"));
    }

    public static UiPatch nothingRemoved(String reason) {
        return UiPatch.of().toast(UiToast.error(reason).title("Nothing removed"));
    }

    private static UiForm form(String formId, String error, String target, String dialogId) {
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
