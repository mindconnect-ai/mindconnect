package ai.mindconnect.credentials.adapter.tool;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.tool.domain.ToolConnection;
import ai.mindconnect.credentials.adapter.memory.InMemoryConnectionRepository;
import ai.mindconnect.credentials.domain.Connection;
import ai.mindconnect.credentials.domain.ConnectionState;
import ai.mindconnect.credentials.domain.OAuth2UserCreds;
import ai.mindconnect.credentials.service.DefaultConnectionService;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.UnaryOperator;

import static org.assertj.core.api.Assertions.assertThat;

class ServiceConnectionsTest {

    private static final UserId ALICE = UserId.of("alice");

    private final DefaultConnectionService service = new DefaultConnectionService(new InMemoryConnectionRepository());

    @Test
    void a_refusal_a_tool_reports_marks_the_stored_connection() {
        Connection stored = service.add(ALICE, "ftp", "Server", Map.of("host", "ftp.example.com", "password", "x"),
                Set.of("password"));
        ToolConnection bound = new ServiceConnections(service, UnaryOperator.identity()).resolve(ALICE, "ftp", null).orElseThrow();
        assertThat(bound.usable()).isTrue();
        assertThat(bound.value("password")).isEqualTo("x");

        bound.reject("The server refused the sign-in.");

        Connection after = service.find(ALICE, stored.id()).orElseThrow();
        assertThat(after.state()).isEqualTo(ConnectionState.ERROR);
        assertThat(after.stateDetail()).isEqualTo("The server refused the sign-in.");
        assertThat(new ServiceConnections(service, UnaryOperator.identity()).resolve(ALICE, "ftp", null).orElseThrow().usable()).isFalse();
    }

    @Test
    void a_resolved_connection_is_renewed_first_and_reads_its_token_by_name() {
        Connection stored = service.attach(ALICE, "microsoft", "Microsoft",
                new OAuth2UserCreds("old", "refresh", Instant.EPOCH, List.of(), Map.of()), Map.of());
        var renewed = new ServiceConnections(service, connection -> connection.withCredentials(
                new OAuth2UserCreds("fresh", "refresh", Instant.EPOCH, List.of(), Map.of()), Instant.EPOCH));

        assertThat(renewed.resolve(ALICE, "microsoft", null).orElseThrow().value(Connection.ACCESS_TOKEN))
                .isEqualTo("fresh");
        // Listing builds a schema: nothing is used, nothing is renewed.
        assertThat(renewed.of(ALICE, "microsoft")).singleElement()
                .satisfies(listed -> assertThat(listed.value(Connection.ACCESS_TOKEN)).isEqualTo("old"));
        assertThat(stored.value("refreshToken")).isNull();
    }
}
