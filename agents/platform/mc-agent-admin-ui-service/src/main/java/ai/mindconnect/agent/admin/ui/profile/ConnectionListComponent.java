package ai.mindconnect.agent.admin.ui.profile;

import ai.mindconnect.ui.model.UiTrigger;
import ai.mindconnect.agent.admin.ui.route.ConnectionRoutes;
import ai.mindconnect.agent.ui.shared.DialogPatch;
import ai.mindconnect.agent.tool.domain.Acquisition;
import ai.mindconnect.agent.tool.domain.ConnectionSpec;
import ai.mindconnect.credentials.domain.Connection;
import ai.mindconnect.credentials.domain.OAuth2UserCreds;
import ai.mindconnect.credentials.oauth.OAuthConnections;
import ai.mindconnect.schema.Schema;
import ai.mindconnect.ui.model.UiAction;
import ai.mindconnect.ui.model.UiField;
import ai.mindconnect.ui.model.UiForm;
import ai.mindconnect.ui.model.UiLink;
import ai.mindconnect.ui.model.UiNode;
import ai.mindconnect.ui.model.UiStack;
import ai.mindconnect.ui.model.UiTable;
import ai.mindconnect.ui.model.UiText;
import ai.mindconnect.workflow.admin.ui.ParamFormFields;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The accounts a user has attached, one card per thing the installed tools
 * ask to be connected.
 *
 * <p>Rendered from the tool source's {@link ConnectionSpec} and its
 * {@link Schema}, so a tool needs no dependency on the UI and a new provider
 * costs no work here.
 */
final class ConnectionListComponent {

    public static final String ID = "profile-connections";
    public static final String FORM_ID = "connection-form";
    public static final String API = "/admin/api/connections";

    private ConnectionListComponent() { }

    public static UiNode render(List<Card> cards, boolean storeAvailable) {
        UiStack stack = UiStack.of(ID).gap(20);
        if (!storeAvailable) {
            stack.child(hint(ID + "-no-store",
                    "This installation keeps no connections, so there is nothing to attach here."));
            return stack;
        }
        if (cards.isEmpty()) {
            stack.child(hint(ID + "-none",
                    "No installed tool asks you to connect an account. Tools that do — a mailbox, "
                            + "a calendar — show up here as soon as they are installed."));
            return stack;
        }
        stack.child(hint(ID + "-note",
                "An account you attach here is yours: it is used when a tool runs for you, in every chat, "
                        + "and nobody else can see it. Passwords are stored encrypted and never shown again."));
        for (Card card : cards) {
            stack.child(card(card));
        }
        return stack;
    }

    public record Card(ConnectionSpec spec, List<Connection> connections, boolean testable) { }

    private static UiNode card(Card card) {
        ConnectionSpec spec = card.spec();
        UiStack stack = UiStack.of(providerId(spec.provider())).gap(8);
        if (spec.description() != null && !spec.description().isBlank()) {
            stack.child(hint(providerId(spec.provider()) + "-about", spec.description()));
        }
        stack.child(table(card));
        if (canAddMore(card)) {
            for (Acquisition acquisition : spec.acquisitions()) {
                if (!(acquisition instanceof Acquisition.Form)) {
                    stack.child(connectLink(spec, acquisition));
                }
            }
        }
        return stack;
    }

    private static boolean canAddMore(Card card) {
        return card.spec().multiple() || card.connections().isEmpty();
    }

    private static UiLink connectLink(ConnectionSpec spec, Acquisition acquisition) {
        String id = providerId(spec.provider()) + "-add-" + acquisition.getClass().getSimpleName().toLowerCase(Locale.ROOT);
        return UiLink.external(id, "/admin/oauth/authorize/" + spec.provider(), acquisition.label()).icon("link");
    }

    public static String providerId(String provider) {
        return ID + "-" + provider;
    }

    public static UiTable table(Card card) {
        ConnectionSpec spec = card.spec();
        List<Connection> connections = card.connections();

        UiTable table = UiTable.of(providerId(spec.provider()) + "-table", spec.title()).stackOnMobile(true)
                .icon(spec.icon() == null ? "link" : spec.icon())
                .column(UiTable.Column.text("label", "Name"))
                .column(UiTable.Column.text("key", "Referred to as"))
                .column(UiTable.Column.text("status", "Status"))
                .rowAction(UiAction.secondary("edit", "Edit").icon("edit")
                        .onClick(ConnectionRoutes.editRow()));
        if (card.testable()) {
            table.rowAction(UiAction.secondary("test", "Test").icon("activity")
                    .onClick(ConnectionRoutes.testRow()));
        }
        if (signsIn(spec)) {
            UiAction reconnect = connections.stream().allMatch(Connection::usable)
                    ? UiAction.secondary("reconnect", "Reconnect")
                    : UiAction.primary("reconnect", "Reconnect");
            table.rowAction(reconnect.icon("refresh").onClick(ConnectionRoutes.reconnectRow()));
        }
        table.rowAction(UiAction.secondary("make-default", "Make default").icon("check")
                        .onClick(ConnectionRoutes.makeDefaultRow()))
                .rowAction(UiAction.danger("remove", "Remove").icon("delete")
                        .confirm("Remove this connection? Tools that used it stop working until you attach "
                                + "another one.")
                        .onClick(ConnectionRoutes.removeRow()));

        if (canAddMore(card)) {
            for (Acquisition acquisition : spec.acquisitions()) {
                if (acquisition instanceof Acquisition.Form) {
                    table.action(addAction(spec, acquisition));
                }
            }
        }
        for (Connection connection : connections) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", connection.id().value());
            row.put("label", connection.label() + (connection.isDefault() ? "  (default)" : ""));
            row.put("key", connection.key());
            row.put("status", status(connection));
            table.row(row);
        }
        return table;
    }

    private static boolean signsIn(ConnectionSpec spec) {
        return spec.acquisitions().stream().anyMatch(Acquisition.OAuth.class::isInstance);
    }

    public static UiNode reconnect(ConnectionSpec spec, Connection connection) {
        String account = connection.settings().get(OAuthConnections.ACCOUNT_SETTING);
        String acquisitionLabel = spec.acquisitions().stream()
                .filter(Acquisition.OAuth.class::isInstance).map(Acquisition::label)
                .findFirst().orElse("Sign in");
        return UiStack.of(FORM_ID).gap(12)
                .child(hint(FORM_ID + "-about", "Sign in again"
                        + (account == null ? "" : " as " + account)
                        + ". The new sign-in replaces the old one in this connection: tools keep referring to it as \""
                        + connection.key() + "\", and its name and default stay as they are."))
                .child(UiLink.external(FORM_ID + "-sign-in",
                        "/admin/oauth/authorize/" + spec.provider() + "?connection=" + connection.id().value(),
                        acquisitionLabel).icon("link"))
                .child(UiAction.secondary(FORM_ID + "-cancel", "Cancel")
                        .onClick(DialogPatch.close(ConnectionUiService.DIALOG_ID)));
    }

    private static UiAction addAction(ConnectionSpec spec, Acquisition acquisition) {
        String id = providerId(spec.provider()) + "-add-" + acquisition.getClass().getSimpleName().toLowerCase(Locale.ROOT);
        return UiAction.primary(id, acquisition.label()).icon("add")
                .onClick(ConnectionRoutes.newConnection(spec.provider()));
    }

    private static String status(Connection connection) {
        if (connection.usable()) return "connected";
        String detail = connection.stateDetail();
        return connection.state().name().toLowerCase() + (detail == null ? "" : " — " + detail);
    }

    public static UiForm form(ConnectionSpec spec, Connection editing, String error) {
        Schema schema = spec.form().map(Acquisition.Form::schema).orElse(null);
        UiTrigger save = editing == null
                ? ConnectionRoutes.add(FORM_ID, spec.provider())
                : ConnectionRoutes.update(FORM_ID, editing.id().value());

        UiForm form = UiForm.of(FORM_ID, null)
                .field(UiField.text("label", "Name", editing == null ? null : editing.label())
                        .asEditable().asRequired()
                        .placeholder("e.g. Work")
                        .hint(editing == null
                                ? "What you call this account. Tools refer to it by a short form of the name."
                                : "Renaming is safe: tools keep referring to it as \"" + editing.key() + "\"."));
        if (editing != null && signedIn(editing)) {
            form.field(UiField.text("signed-in", "Account",
                    "Signed in at the provider. Reconnect renews the sign-in; to use another account, "
                            + "connect it as a second one."));
        } else if (schema != null) {
            ParamFormFields.addTo(form, schema, null, editing == null ? Map.of() : settingsOf(editing));
        }
        form.action(UiAction.primary(FORM_ID + "-save", editing == null ? "Connect" : "Save").icon("link")
                        .onClick(save))
                .action(UiAction.secondary(FORM_ID + "-cancel", "Cancel")
                        .onClick(DialogPatch.close(ConnectionUiService.DIALOG_ID)));
        if (error != null) {
            form.error(error);
        }
        return form;
    }

    public static boolean signedIn(Connection connection) {
        return connection.credentials() instanceof OAuth2UserCreds;
    }

    private static Map<String, String> settingsOf(Connection connection) {
        return connection.settings();
    }

    private static UiText hint(String id, String text) {
        UiText node = UiText.of(id, text);
        node.withCssClass("sui-hint");
        return node;
    }
}
