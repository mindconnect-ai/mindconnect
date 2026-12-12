package ai.mindconnect.agent.admin.ui.namespace;

import ai.mindconnect.ui.model.UiTrigger;
import ai.mindconnect.agent.admin.ui.route.NamespaceGroupRoutes;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.namespace.domain.Email;
import ai.mindconnect.ui.model.UiAction;
import ai.mindconnect.ui.model.UiField;
import ai.mindconnect.ui.model.UiForm;
import ai.mindconnect.ui.model.UiTable;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Namespaces screen: the groups table of a namespace with its members, and the form that makes a
 * group or sets its members.
 */
final class NamespaceGroupComponent {

    private NamespaceGroupComponent() {
    }

    public static String tableId(Namespace ns) {
        return "namespace-" + ns.value() + "-groups";
    }

    public static UiTable table(Namespace ns, Map<String, Set<Email>> groups) {
        String tableId = tableId(ns);
        UiTable table = UiTable.of(tableId, "Groups").stackOnMobile(true).icon("users")
                .column(UiTable.Column.text("group", "Group"))
                .column(UiTable.Column.text("members", "Members"))
                .action(UiAction.secondary(tableId + "-add", "New group…").icon("add")
                        .onClick(NamespaceGroupRoutes.newGroup(ns.value())))
                .rowAction(UiAction.secondary("edit", "Members…").icon("edit")
                        .onClick(NamespaceGroupRoutes.editRow(ns.value())))
                .rowAction(UiAction.danger("delete", "Delete").icon("delete")
                        .confirm("Delete this group? Agents, tools and the rest restricted to it are then no "
                                + "longer open to its members.")
                        .onClick(NamespaceGroupRoutes.deleteRow(ns.value())));
        groups.forEach((name, members) -> {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", name);
            row.put("group", name);
            row.put("members", members.isEmpty() ? "nobody yet" : members.stream().map(Email::value).sorted()
                    .collect(Collectors.joining(", ")));
            table.row(row);
        });
        return table;
    }

    public static UiForm form(String formId, String group, Collection<Email> members, String error,
                              UiTrigger save, UiTrigger close) {
        String text = members.stream().map(Email::value).sorted().collect(Collectors.joining("\n"));
        UiField name = group == null
                ? UiField.text("name", "Name", null).asEditable().asRequired()
                        .placeholder("e.g. support, research")
                        .hint("Grants name it as group:<name>.")
                : UiField.hidden("name", group);
        UiForm form = UiForm.of(formId, null)
                .field(name)
                .field(UiField.textarea("members", "Members", text.isEmpty() ? null : text).asEditable()
                        .placeholder("e-mail addresses, one per line or separated by commas")
                        .hint("The addresses they sign in with; they need not have signed in yet."))
                .action(UiAction.primary(formId + "-save", "Save").icon("save")
                        .onClick(save))
                .action(UiAction.secondary(formId + "-cancel", "Cancel")
                        .onClick(close));
        if (error != null) {
            form.error(error);
        }
        return form;
    }
}
