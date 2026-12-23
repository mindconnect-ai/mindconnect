package ai.mindconnect.agent.api.rest.connection;

import ai.mindconnect.agent.api.service.ApiList;
import ai.mindconnect.agent.api.service.connection.ConnectionApiService;
import ai.mindconnect.agent.api.service.connection.ConnectionEdit;
import ai.mindconnect.agent.api.service.connection.ConnectionProviderView;
import ai.mindconnect.agent.api.service.connection.ConnectionTestView;
import ai.mindconnect.agent.api.service.connection.ConnectionView;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** External REST API for the accounts a caller connected for their tools: what {@link ConnectionApiService} does, as JSON. */
@Tag(name = "Connections", description = "The accounts at other services a user's tools work with.")
@RestController
@RequestMapping("/api/connections")
public class ConnectionApiController {

    private static final String REFUSALS = " Refused with 400 (invalid) for a provider no installed tool asks "
            + "for, one that is connected by signing in only, or a required value that is missing, 404 "
            + "(not_found) for a connection that is not the caller's and 503 (not_configured) where the "
            + "application keeps no connections; the body is {error, code}.";

    private final ConnectionApiService connectionApiService;

    public ConnectionApiController(ManagementRuntime runtime) {
        this.connectionApiService = new ConnectionApiService(runtime);
    }

    @Operation(summary = "List the providers",
            description = "The services the installed tools ask an account for. `form` is the JSON schema of the "
                    + "values an account is added with, a field of format password being a secret; it is null "
                    + "where `signIn` is the only way, which a browser does. `multiple` says whether a user may "
                    + "hold several accounts, `testable` whether an account can be tested.")
    @GetMapping("/providers")
    public ApiList<ConnectionProviderView> getProviders() {
        return ApiList.of(connectionApiService.getProviders());
    }

    @Operation(summary = "List the caller's connections",
            description = "All of them, or those at one `provider`. `key` is what a tool refers to the account "
                    + "by, `state` is connected, expired or error with `stateDetail`, `settings` are its values "
                    + "that are not secret. Passwords and tokens are never answered.")
    @GetMapping
    public ApiList<ConnectionView> getConnections(@RequestParam(required = false) String provider) {
        return ApiList.of(connectionApiService.getConnections(provider));
    }

    @Operation(summary = "Get one of the caller's connections")
    @GetMapping("/{id}")
    public ConnectionView getConnection(@PathVariable String id) {
        return connectionApiService.getConnection(id);
    }

    @Operation(summary = "Add a connection",
            description = "Body {provider, label?, values}: `values` by the fields of the provider's form; a "
                    + "field the form does not have is dropped." + REFUSALS)
    @PostMapping
    public ConnectionView add(@RequestBody ConnectionEdit edit) {
        return connectionApiService.add(edit);
    }

    @Operation(summary = "Change a connection",
            description = "Body {label?, values}: replaces the values; a secret left out or blank keeps the "
                    + "stored one. Of an account made by signing in only the label changes." + REFUSALS)
    @PutMapping("/{id}")
    public ConnectionView update(@PathVariable String id, @RequestBody ConnectionEdit edit) {
        return connectionApiService.update(id, edit);
    }

    @Operation(summary = "Test a connection",
            description = "Answers {ok, message, connection}: a failed test marks the account unusable, which "
                    + "`connection` shows. 400 (invalid) where the provider's tools offer no test." + REFUSALS)
    @PostMapping("/{id}/test")
    public ConnectionTestView test(@PathVariable String id) {
        return connectionApiService.test(id);
    }

    @Operation(summary = "Make a connection the default",
            description = "The account a tool uses when a call names none." + REFUSALS)
    @PostMapping("/{id}/default")
    public ConnectionView makeDefault(@PathVariable String id) {
        return connectionApiService.makeDefault(id);
    }

    @Operation(summary = "Remove a connection", description = REFUSALS)
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> remove(@PathVariable String id) {
        connectionApiService.remove(id);
        return ResponseEntity.noContent().build();
    }
}
