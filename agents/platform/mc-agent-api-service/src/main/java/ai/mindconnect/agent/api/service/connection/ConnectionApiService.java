package ai.mindconnect.agent.api.service.connection;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.api.service.NotConfiguredException;
import ai.mindconnect.agent.api.service.auth.RequestRefusedException;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.tool.domain.Acquisition;
import ai.mindconnect.agent.tool.domain.ConnectionSpec;
import ai.mindconnect.agent.tool.domain.ConnectionTest;
import ai.mindconnect.credentials.domain.Connection;
import ai.mindconnect.credentials.domain.ConnectionId;
import ai.mindconnect.credentials.domain.OAuth2UserCreds;
import ai.mindconnect.credentials.port.in.ConnectionService;
import ai.mindconnect.schema.Schema;

/**
 * The accounts a caller connected for their tools: the providers that ask for one, and the caller's accounts,
 * added from a provider's form, changed, tested, made the default and removed. Always the caller's. An account
 * made by signing in at the provider is made in a browser, not here; here it is renamed, tested and removed.
 */
public final class ConnectionApiService {

    private final ManagementRuntime runtime;

    public ConnectionApiService(ManagementRuntime runtime) {
        this.runtime = runtime;
    }

    public List<ConnectionProviderView> getProviders() {
        ConnectionService service = service();
        return service.getConnectionSpecs().stream().map(spec -> new ConnectionProviderView(spec.provider(),
                spec.title(), spec.description(), spec.icon(), spec.multiple(),
                spec.acquisitions().stream().anyMatch(Acquisition.OAuth.class::isInstance),
                service.findConnectionTester(spec.provider()).isPresent(),
                spec.form().map(form -> form.schema().toMap()).orElse(null))).toList();
    }

    public List<ConnectionView> getConnections(String provider) {
        ConnectionService service = service();
        return service.getConnectionSpecs().stream().map(ConnectionSpec::provider)
                .filter(known -> provider == null || provider.equals(known))
                .flatMap(known -> service.getConnections(caller(), known).stream())
                .map(ConnectionView::of).toList();
    }

    public ConnectionView getConnection(String id) {
        return ConnectionView.of(stored(id));
    }

    public ConnectionView add(ConnectionEdit edit) {
        Schema form = formOf(edit.provider());
        Map<String, String> values = valuesOf(form, edit);
        requireValues(form, values, Set.of());
        return ConnectionView.of(service().add(caller(), edit.provider(), edit.label(), values,
                ConnectionService.secretFields(form)));
    }

    public ConnectionView update(String id, ConnectionEdit edit) {
        Connection stored = stored(id);
        if (stored.credentials() instanceof OAuth2UserCreds) {
            service().rename(caller(), stored.id(), edit.label());
            return getConnection(id);
        }
        Schema form = formOf(stored.provider());
        Map<String, String> values = valuesOf(form, edit);
        Set<String> secretFields = ConnectionService.secretFields(form);
        requireValues(form, values, secretFields);
        service().update(caller(), stored.id(), edit.label(), values, secretFields);
        return getConnection(id);
    }

    public ConnectionTestView test(String id) {
        Connection stored = stored(id);
        ConnectionTest result = service().test(caller(), stored.id()).orElseThrow(() ->
                new IllegalArgumentException("The " + stored.provider() + " tools offer no test"));
        return new ConnectionTestView(result.ok(), result.message(), getConnection(id));
    }

    public ConnectionView makeDefault(String id) {
        service().setDefault(caller(), stored(id).id());
        return getConnection(id);
    }

    public void remove(String id) {
        service().remove(caller(), stored(id).id());
    }

    private Connection stored(String id) {
        return service().find(caller(), ConnectionId.of(id)).orElseThrow(() -> new RequestRefusedException(
                RequestRefusedException.Reason.NOT_FOUND, "No such connection"));
    }

    private Schema formOf(String provider) {
        ConnectionSpec spec = provider == null ? null : service().findConnectionSpec(provider).orElse(null);
        if (spec == null) {
            throw new IllegalArgumentException("No installed tool asks for a \"" + provider + "\" connection");
        }
        return spec.form().map(Acquisition.Form::schema).orElseThrow(() -> new IllegalArgumentException(
                "A " + spec.title() + " account is connected by signing in, not over the API"));
    }

    /** Exactly the fields of the form, so nothing else a body carries is stored. */
    private static Map<String, String> valuesOf(Schema form, ConnectionEdit edit) {
        Map<String, String> values = new LinkedHashMap<>();
        if (form.getProperties() != null) {
            form.getProperties().keySet().forEach(name -> {
                String value = edit.values() == null ? null : edit.values().get(name);
                values.put(name, value == null ? "" : value.strip());
            });
        }
        return values;
    }

    private static void requireValues(Schema form, Map<String, String> values, Set<String> mayStayBlank) {
        if (form.getRequired() == null) return;
        List<String> missing = form.getRequired().stream()
                .filter(name -> !mayStayBlank.contains(name))
                .filter(name -> values.getOrDefault(name, "").isBlank())
                .toList();
        if (!missing.isEmpty()) {
            throw new IllegalArgumentException("Missing: " + String.join(", ", missing));
        }
    }

    private UserId caller() {
        return runtime.scope().user();
    }

    private ConnectionService service() {
        return runtime.find(ConnectionService.class).orElseThrow(() -> new NotConfiguredException("Keeping connections"));
    }
}
