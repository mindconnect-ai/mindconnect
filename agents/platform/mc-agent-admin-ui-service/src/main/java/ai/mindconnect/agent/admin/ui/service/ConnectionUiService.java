package ai.mindconnect.agent.admin.ui.service;

import ai.mindconnect.ui.endpoint.UiDelete;
import ai.mindconnect.ui.endpoint.UiEndpoint;
import ai.mindconnect.ui.endpoint.UiGet;
import ai.mindconnect.ui.endpoint.UiPost;
import ai.mindconnect.ui.endpoint.UiValue;
import ai.mindconnect.agent.admin.setup.ToolConnectionService;
import ai.mindconnect.agent.admin.ui.component.ConnectionListComponent;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.tool.domain.Acquisition;
import ai.mindconnect.agent.tool.domain.ConnectionSpec;
import ai.mindconnect.agent.tool.domain.ConnectionTest;
import ai.mindconnect.credentials.domain.Connection;
import ai.mindconnect.credentials.domain.ConnectionId;
import ai.mindconnect.credentials.port.in.ConnectionService;
import ai.mindconnect.agent.ui.shared.FormBody;
import ai.mindconnect.schema.Schema;
import ai.mindconnect.ui.model.UiDialog;
import ai.mindconnect.ui.model.UiNode;
import ai.mindconnect.ui.model.UiPatch;
import ai.mindconnect.ui.model.UiToast;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Attaching and detaching the signed-in user's own accounts.
 *
 * <p>Everything here acts on the caller's own connections: a connection id
 * that is not theirs is answered like one that does not exist. Nothing is
 * rendered by a tool — the dialog is built from the provider's
 * {@link Schema}, so a new provider costs no work here.
 */
@UiEndpoint(name = "Connection", value = ConnectionListComponent.API, routes = "ai.mindconnect.agent.admin.ui.route")
public class ConnectionUiService {

    static final String DIALOG_ID = "connection-dialog";

    private final ToolConnectionService toolConnectionService;

    public ConnectionUiService(ToolConnectionService toolConnectionService) {
        this.toolConnectionService = Objects.requireNonNull(toolConnectionService, "toolConnectionService");
    }

    /** The profile's cards: one per provider the installed tools ask to be connected, with this user's accounts. */
    public List<ConnectionListComponent.Card> cards(UserId user) {
        return toolConnectionService.specs().stream()
                .map(spec -> new ConnectionListComponent.Card(spec, toolConnectionService.of(user, spec.provider()),
                        toolConnectionService.tester(spec.provider()).isPresent()))
                .toList();
    }

    /** Whether this host keeps users' accounts at all. */
    public boolean available() {
        return toolConnectionService.available();
    }

    @UiGet("/{provider}/new")
    public UiPatch newConnection(String provider) {
        return toolConnectionService.spec(provider)
                .map(spec -> dialog("Connect " + spec.title(),
                        ConnectionListComponent.form(spec, null, null)))
                .orElseGet(() -> UiPatch.of().toast(unknownProvider(provider)));
    }

    @UiGet("/{id}/edit")
    public UiPatch edit(@UiValue UserId me, String id) {
        return found(me, id)
                .map(connection -> toolConnectionService.spec(connection.provider())
                        .map(spec -> dialog("Edit " + connection.label(),
                                ConnectionListComponent.form(spec, connection, null)))
                        .orElseGet(() -> UiPatch.of().toast(unknownProvider(connection.provider()))))
                .orElseGet(() -> UiPatch.of().toast(gone()));
    }

    /**
     * The dialog that starts signing in again. Only for the caller's own
     * connections that were made by signing in; the sign-in itself checks
     * that again, since its link can be typed by hand.
     */
    @UiGet("/{id}/reconnect")
    public UiPatch reconnect(@UiValue UserId me, String id) {
        Connection stored = found(me, id).orElse(null);
        if (stored == null) {
            return UiPatch.of().toast(gone());
        }
        if (!ConnectionListComponent.signedIn(stored)) {
            return UiPatch.of().toast(UiToast.info("\"" + stored.label() + "\" was not made by signing in at "
                    + "the provider. Edit it to change its password.").title("Nothing to reconnect"));
        }
        return toolConnectionService.spec(stored.provider())
                .map(spec -> dialog("Reconnect " + stored.label(), ConnectionListComponent.reconnect(spec, stored)))
                .orElseGet(() -> UiPatch.of().toast(unknownProvider(stored.provider())));
    }

    // Under /add/…: a provider and a connection id are both one path segment.
    @UiPost("/add/{provider}")
    public UiPatch add(@UiValue UserId me, String provider,
                       Map<String, Object> raw) {
        ConnectionSpec spec = toolConnectionService.spec(provider).orElse(null);
        ConnectionService service = toolConnectionService.service().orElse(null);
        if (spec == null || service == null) {
            return UiPatch.of().toast(unknownProvider(provider));
        }
        FormBody body = new FormBody(raw);
        String label = body.str("label");
        Map<String, String> values = values(spec, raw);
        List<String> missing = missing(spec, values, Set.of());
        if (!missing.isEmpty()) {
            return dialog("Connect " + spec.title(), ConnectionListComponent.form(spec, null, needed(missing)));
        }
        try {
            Connection created = service.add(me, provider, label, values, secretFields(spec));
            // Tried out right away, while the person who typed the password
            // is still looking: a wrong one is corrected now or never.
            return refreshed(me, spec).toast(tested(created,
                    "\"" + created.label() + "\" is connected. Tools refer to it as " + created.key() + ".",
                    spec.title() + " connected"));
        } catch (IllegalArgumentException e) {
            return dialog("Connect " + spec.title(), ConnectionListComponent.form(spec, null, e.getMessage()));
        }
    }

    /**
     * Saves an edit; a blank secret keeps the stored one. A connection made
     * by signing in is only renamed — its form has nothing else, and its
     * token and app registration must survive the save.
     */
    @UiPost("/{id}")
    public UiPatch update(@UiValue UserId me, String id,
                          Map<String, Object> raw) {
        Connection stored = found(me, id).orElse(null);
        ConnectionService service = toolConnectionService.service().orElse(null);
        if (stored == null || service == null) {
            return UiPatch.of().toast(gone());
        }
        ConnectionSpec spec = toolConnectionService.spec(stored.provider()).orElse(null);
        if (spec == null) {
            return UiPatch.of().toast(unknownProvider(stored.provider()));
        }
        FormBody body = new FormBody(raw);
        if (ConnectionListComponent.signedIn(stored)) {
            Connection saved = service.rename(me, stored.id(), body.str("label")).orElse(stored);
            return refreshed(me, spec).toast(UiToast.success("Saved.").title(saved.label()));
        }
        Map<String, String> values = values(spec, raw);
        // A blank secret means "keep the stored one", so it is not missing here.
        List<String> missing = missing(spec, values, secretFields(spec));
        if (!missing.isEmpty()) {
            return dialog("Edit " + stored.label(), ConnectionListComponent.form(spec, stored, needed(missing)));
        }
        try {
            service.update(me, stored.id(), body.str("label"), values, secretFields(spec));
            Connection saved = found(me, id).orElse(stored);
            return refreshed(me, spec).toast(tested(saved, "Saved.", saved.label()));
        } catch (IllegalArgumentException e) {
            return dialog("Edit " + stored.label(), ConnectionListComponent.form(spec, stored, e.getMessage()));
        }
    }

    @UiPost("/{id}/test")
    public UiPatch test(@UiValue UserId me, String id) {
        Connection stored = found(me, id).orElse(null);
        if (stored == null) {
            return UiPatch.of().toast(gone());
        }
        ConnectionTest result = toolConnectionService.test(stored).orElse(null);
        ConnectionSpec spec = toolConnectionService.spec(stored.provider()).orElse(null);
        UiPatch patch = spec == null ? UiPatch.of() : refreshed(me, spec);
        if (result == null) {
            return patch.toast(UiToast.info("The " + (spec == null ? stored.provider() : spec.title())
                    + " tools offer no test. Use one of them and see.").title(stored.label()));
        }
        return patch.toast(verdict(stored, result));
    }

    /** Makes one the default: what a call takes when it names none. */
    @UiPost("/{id}/default")
    public UiPatch makeDefault(@UiValue UserId me, String id) {
        Connection stored = found(me, id).orElse(null);
        if (stored == null) {
            return UiPatch.of().toast(gone());
        }
        toolConnectionService.service().ifPresent(service -> service.setDefault(me, stored.id()));
        ConnectionSpec spec = toolConnectionService.spec(stored.provider()).orElse(null);
        UiPatch patch = spec == null ? UiPatch.of() : refreshed(me, spec);
        return patch.toast(UiToast.success("\"" + stored.label() + "\" is now used when a call names none.")
                .title("Default set"));
    }

    /** The next one takes over as default. */
    @UiDelete("/{id}")
    public UiPatch remove(@UiValue UserId me, String id) {
        Connection stored = found(me, id).orElse(null);
        if (stored == null) {
            return UiPatch.of().toast(gone());
        }
        toolConnectionService.service().ifPresent(service -> service.remove(me, stored.id()));
        ConnectionSpec spec = toolConnectionService.spec(stored.provider()).orElse(null);
        UiPatch patch = spec == null ? UiPatch.of() : refreshed(me, spec);
        return patch.toast(UiToast.success("\"" + stored.label() + "\" is no longer connected.")
                .title("Removed"));
    }

    @UiPost("/dialog/close")
    public UiPatch close() {
        return UiPatch.of().patch(UiPatch.Operation.remove(DIALOG_ID));
    }

    private UiPatch refreshed(UserId user, ConnectionSpec spec) {
        return UiPatch.of()
                .patch(UiPatch.Operation.remove(DIALOG_ID))
                .patch(UiPatch.Operation.replace(
                        ConnectionListComponent.providerId(spec.provider()) + "-table",
                        ConnectionListComponent.table(new ConnectionListComponent.Card(
                                spec, toolConnectionService.of(user, spec.provider()),
                                toolConnectionService.tester(spec.provider()).isPresent()))));
    }

    /** The test's verdict when the provider offers one: a save that fails its test is worth more than "Saved." */
    private UiToast tested(Connection saved, String message, String title) {
        return toolConnectionService.test(saved)
                .map(result -> verdict(saved, result))
                .orElseGet(() -> UiToast.success(message).title(title));
    }

    private static UiToast verdict(Connection connection, ConnectionTest result) {
        return result.ok()
                ? UiToast.success(result.message()).title("\"" + connection.label() + "\" works")
                : UiToast.error(result.message()).title("\"" + connection.label() + "\" does not work yet").sticky();
    }

    private Optional<Connection> found(UserId user, String id) {
        return toolConnectionService.service().flatMap(service -> service.find(user, ConnectionId.of(id)));
    }

    /**
     * The form's fields, by the schema's property names — everything else in
     * the body (the label, a CSRF echo) is left out rather than stored.
     */
    private static Map<String, String> values(ConnectionSpec spec, Map<String, Object> raw) {
        Schema schema = spec.form().map(Acquisition.Form::schema).orElse(null);
        if (schema == null || schema.getProperties() == null) {
            return Map.of();
        }
        Map<String, String> values = new LinkedHashMap<>();
        schema.getProperties().keySet().forEach(name -> {
            Object value = raw.get(name);
            values.put(name, value == null ? "" : String.valueOf(value).strip());
        });
        return values;
    }

    /** The store does not know the schema, so this is the one place the requirement is enforced. */
    private static List<String> missing(ConnectionSpec spec, Map<String, String> values, Set<String> allowedBlank) {
        Schema schema = spec.form().map(Acquisition.Form::schema).orElse(null);
        if (schema == null || schema.getRequired() == null) return List.of();
        return schema.getRequired().stream()
                .filter(name -> !allowedBlank.contains(name))
                .filter(name -> values.getOrDefault(name, "").isBlank())
                .toList();
    }

    private static String needed(List<String> missing) {
        return (missing.size() == 1 ? "\"" + missing.get(0) + "\" is" : String.join(", ", missing) + " are")
                + " required.";
    }

    private static Set<String> secretFields(ConnectionSpec spec) {
        return ToolConnectionService.secretFields(spec.form().map(Acquisition.Form::schema).orElse(null));
    }

    private static UiPatch dialog(String title, UiNode body) {
        UiDialog dialog = UiDialog.of(title, null, body);
        dialog.setId(DIALOG_ID);
        return UiPatch.of()
                .patch(UiPatch.Operation.remove(DIALOG_ID))
                .patch(UiPatch.Operation.append("sui-dialogs", dialog));
    }

    private static UiToast unknownProvider(String provider) {
        return UiToast.error("No installed tool asks for a \"" + provider + "\" connection.")
                .title("Nothing to connect");
    }

    private static UiToast gone() {
        return UiToast.info("That connection is not there any more.").title("Nothing to change");
    }

}
