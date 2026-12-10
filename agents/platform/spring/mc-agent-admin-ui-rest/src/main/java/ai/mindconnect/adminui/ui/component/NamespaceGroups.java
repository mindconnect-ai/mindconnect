package ai.mindconnect.adminui.ui.component;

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
 * The groups of a namespace, for its managers: a table of each group with its members, and the form that
 * makes a group or sets its members. A grant on an agent, tool, MCP server, vector store or skill names a
 * group as {@code group:<name>}.
 */
public final class NamespaceGroups {

    private NamespaceGroups() {
    }

    /** The id of the groups table of {@code ns} — replaced in place after a group changes. */
    public static String tableId(Namespace ns) {
        return "namespace-" + ns.value() + "-groups";
    }

    /**
     * Each group of {@code ns} with its members.
     *
     * @param namespacesApi where the namespace endpoints live, {@code /{id}/groups} below it
     */
    public static UiTable table(Namespace ns, Map<String, Set<Email>> groups, String namespacesApi) {
        String base = namespacesApi + "/" + ns.value() + "/groups";
        String tableId = tableId(ns);
        UiTable table = UiTable.of(tableId, "Groups").stackOnMobile(true).icon("users")
                .column(UiTable.Column.text("group", "Group"))
                .column(UiTable.Column.text("members", "Members"))
                .action(UiAction.secondary(tableId + "-add", "New group…").icon("add")
                        .dispatch("GET", base + "/new"))
                .rowAction(UiAction.secondary("edit", "Members…").icon("edit")
                        .dispatch("GET", base + "/{id}/edit"))
                .rowAction(UiAction.danger("delete", "Delete").icon("delete")
                        .confirm("Delete this group? Agents, tools and the rest restricted to it are then no "
                                + "longer open to its members.")
                        .dispatch("DELETE", base + "/{id}"));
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

    /**
     * The form that makes a group or sets its members; {@code group} null for a new one, whose name is asked.
     * {@code error} keeps it open with the reason, {@code target} is where it posts, {@code close} what the
     * cancel action calls.
     */
    public static UiForm form(String formId, String group, Collection<Email> members, String error,
                              String target, String close) {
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
                        .dispatch("POST", target, formId))
                .action(UiAction.secondary(formId + "-cancel", "Cancel")
                        .dispatch("POST", close));
        if (error != null) {
            form.error(error);
        }
        return form;
    }
}
