package ai.mindconnect.agent.admin.ui.profile;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.tool.domain.Acquisition;
import ai.mindconnect.agent.tool.domain.ConnectionSpec;
import ai.mindconnect.agent.tool.domain.ConnectionTest;
import ai.mindconnect.agent.ui.shared.DialogPatch;
import ai.mindconnect.agent.ui.shared.FormBody;
import ai.mindconnect.credentials.domain.Connection;
import ai.mindconnect.credentials.domain.ConnectionId;
import ai.mindconnect.credentials.port.in.ConnectionService;
import ai.mindconnect.schema.Schema;
import ai.mindconnect.ui.endpoint.UiDelete;
import ai.mindconnect.ui.endpoint.UiEndpoint;
import ai.mindconnect.ui.endpoint.UiGet;
import ai.mindconnect.ui.endpoint.UiPost;
import ai.mindconnect.ui.endpoint.UiValue;
import ai.mindconnect.ui.model.UiPatch;
import ai.mindconnect.ui.model.UiToast;

/**
 * Profile page, Connections tab: attaches, signs in again, tests and detaches the user's own
 * accounts.
 */
@UiEndpoint(name = "Connection", value = ConnectionListComponent.API, routes = "ai.mindconnect.agent.admin.ui.route")
public class ConnectionUiService {

    static final String DIALOG_ID = "connection-dialog";

    private final ManagementRuntime runtime;

    public ConnectionUiService(ManagementRuntime runtime) {
        this.runtime = Objects.requireNonNull(runtime, "runtime");
    }

    public List<ConnectionListComponent.Card> cards(UserId user) {
        return connectionService().map(service -> service.getConnectionSpecs().stream()
                .map(spec -> card(service, user, spec)).toList()).orElse(List.of());
    }

    public boolean available() {
        return connectionService().isPresent();
    }

    @UiGet("/{provider}/new")
    public UiPatch newConnection(String provider) {
        return connectionSpecOf(provider)
                .map(spec -> DialogPatch.open(DIALOG_ID, "Connect " + spec.title(),
                        ConnectionListComponent.form(spec, null, null)))
                .orElseGet(() -> UiPatch.of().toast(unknownProvider(provider)));
    }

    @UiGet("/{id}/edit")
    public UiPatch edit(@UiValue UserId me, String id) {
        return found(me, id)
                .map(connection -> connectionSpecOf(connection.provider())
                        .map(spec -> DialogPatch.open(DIALOG_ID, "Edit " + connection.label(),
                                ConnectionListComponent.form(spec, connection, null)))
                        .orElseGet(() -> UiPatch.of().toast(unknownProvider(connection.provider()))))
                .orElseGet(() -> UiPatch.of().toast(gone()));
    }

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
        return connectionSpecOf(stored.provider())
                .map(spec -> DialogPatch.open(DIALOG_ID, "Reconnect " + stored.label(),
                        ConnectionListComponent.reconnect(spec, stored)))
                .orElseGet(() -> UiPatch.of().toast(unknownProvider(stored.provider())));
    }

    @UiPost("/add/{provider}")
    public UiPatch add(@UiValue UserId me, String provider,
                       Map<String, Object> raw) {
        ConnectionSpec spec = connectionSpecOf(provider).orElse(null);
        if (spec == null) {
            return UiPatch.of().toast(unknownProvider(provider));
        }
        FormBody body = new FormBody(raw);
        String label = body.str("label");
        Map<String, String> values = values(spec, raw);
        List<String> missing = missing(spec, values, Set.of());
        if (!missing.isEmpty()) {
            return DialogPatch.open(DIALOG_ID, "Connect " + spec.title(), ConnectionListComponent.form(spec, null,
                    needed(missing)));
        }
        try {
            Connection created = connectionService().orElseThrow().add(me, provider, label, values, secretFields(spec));
            UiToast verdict = tested(created,
                    "\"" + created.label() + "\" is connected. Tools refer to it as " + created.key() + ".",
                    spec.title() + " connected");
            return refreshed(me, spec).toast(verdict);
        } catch (IllegalArgumentException e) {
            return DialogPatch.open(DIALOG_ID, "Connect " + spec.title(), ConnectionListComponent.form(spec, null,
                    e.getMessage()));
        }
    }

    @UiPost("/{id}")
    public UiPatch update(@UiValue UserId me, String id,
                          Map<String, Object> raw) {
        Connection stored = found(me, id).orElse(null);
        if (stored == null) {
            return UiPatch.of().toast(gone());
        }
        ConnectionSpec spec = connectionSpecOf(stored.provider()).orElse(null);
        if (spec == null) {
            return UiPatch.of().toast(unknownProvider(stored.provider()));
        }
        FormBody body = new FormBody(raw);
        if (ConnectionListComponent.signedIn(stored)) {
            Connection saved = connectionService().orElseThrow().rename(me, stored.id(), body.str("label")).orElse(stored);
            return refreshed(me, spec).toast(UiToast.success("Saved.").title(saved.label()));
        }
        Map<String, String> values = values(spec, raw);
        List<String> missing = missing(spec, values, secretFields(spec));
        if (!missing.isEmpty()) {
            return DialogPatch.open(DIALOG_ID, "Edit " + stored.label(), ConnectionListComponent.form(spec, stored,
                    needed(missing)));
        }
        try {
            connectionService().orElseThrow().update(me, stored.id(), body.str("label"), values, secretFields(spec));
            Connection saved = found(me, id).orElse(stored);
            UiToast verdict = tested(saved, "Saved.", saved.label());
            return refreshed(me, spec).toast(verdict);
        } catch (IllegalArgumentException e) {
            return DialogPatch.open(DIALOG_ID, "Edit " + stored.label(), ConnectionListComponent.form(spec, stored,
                    e.getMessage()));
        }
    }

    @UiPost("/{id}/test")
    public UiPatch test(@UiValue UserId me, String id) {
        Connection stored = found(me, id).orElse(null);
        if (stored == null) {
            return UiPatch.of().toast(gone());
        }
        ConnectionTest result = connectionService().orElseThrow().test(me, stored.id()).orElse(null);
        ConnectionSpec spec = connectionSpecOf(stored.provider()).orElse(null);
        UiPatch patch = spec == null ? UiPatch.of() : refreshed(me, spec);
        if (result == null) {
            return patch.toast(UiToast.info("The " + (spec == null ? stored.provider() : spec.title())
                    + " tools offer no test. Use one of them and see.").title(stored.label()));
        }
        return patch.toast(verdict(stored, result));
    }

    @UiPost("/{id}/default")
    public UiPatch makeDefault(@UiValue UserId me, String id) {
        Connection stored = found(me, id).orElse(null);
        if (stored == null) {
            return UiPatch.of().toast(gone());
        }
        connectionService().orElseThrow().setDefault(me, stored.id());
        ConnectionSpec spec = connectionSpecOf(stored.provider()).orElse(null);
        UiPatch patch = spec == null ? UiPatch.of() : refreshed(me, spec);
        return patch.toast(UiToast.success("\"" + stored.label() + "\" is now used when a call names none.")
                .title("Default set"));
    }

    @UiDelete("/{id}")
    public UiPatch remove(@UiValue UserId me, String id) {
        Connection stored = found(me, id).orElse(null);
        if (stored == null) {
            return UiPatch.of().toast(gone());
        }
        connectionService().orElseThrow().remove(me, stored.id());
        ConnectionSpec spec = connectionSpecOf(stored.provider()).orElse(null);
        UiPatch patch = spec == null ? UiPatch.of() : refreshed(me, spec);
        return patch.toast(UiToast.success("\"" + stored.label() + "\" is no longer connected.")
                .title("Removed"));
    }

    private UiPatch refreshed(UserId user, ConnectionSpec spec) {
        return UiPatch.of()
                .patch(UiPatch.Operation.remove(DIALOG_ID))
                .patch(UiPatch.Operation.replace(
                        ConnectionListComponent.providerId(spec.provider()) + "-table",
                        ConnectionListComponent.table(card(connectionService().orElseThrow(), user, spec))));
    }

    private static ConnectionListComponent.Card card(ConnectionService service, UserId user, ConnectionSpec spec) {
        return new ConnectionListComponent.Card(spec, service.getConnections(user, spec.provider()),
                service.findConnectionTester(spec.provider()).isPresent());
    }

    private UiToast tested(Connection saved, String message, String title) {
        return connectionService().orElseThrow().test(saved.userId(), saved.id())
                .map(result -> verdict(saved, result))
                .orElseGet(() -> UiToast.success(message).title(title));
    }

    private static UiToast verdict(Connection connection, ConnectionTest result) {
        return result.ok()
                ? UiToast.success(result.message()).title("\"" + connection.label() + "\" works")
                : UiToast.error(result.message()).title("\"" + connection.label() + "\" does not work yet").sticky();
    }

    private Optional<Connection> found(UserId user, String id) {
        return connectionService().flatMap(service -> service.find(user, ConnectionId.of(id)));
    }

    private Optional<ConnectionSpec> connectionSpecOf(String provider) {
        return connectionService().flatMap(service -> service.findConnectionSpec(provider));
    }

    private Optional<ConnectionService> connectionService() {
        return runtime.find(ConnectionService.class);
    }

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
        return ConnectionService.secretFields(spec.form().map(Acquisition.Form::schema).orElse(null));
    }

    private static UiToast unknownProvider(String provider) {
        return UiToast.error("No installed tool asks for a \"" + provider + "\" connection.")
                .title("Nothing to connect");
    }

    private static UiToast gone() {
        return UiToast.info("That connection is not there any more.").title("Nothing to change");
    }

}
