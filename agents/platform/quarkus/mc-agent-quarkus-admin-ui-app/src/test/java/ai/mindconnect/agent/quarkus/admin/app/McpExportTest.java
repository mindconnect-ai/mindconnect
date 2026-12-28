package ai.mindconnect.agent.quarkus.admin.app;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.CookieManager;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.time.Duration;

import org.junit.jupiter.api.Test;

import io.quarkus.test.common.http.TestHTTPResource;
import io.quarkus.test.junit.QuarkusTest;

/**
 * MCP exports in the application: one made on its screen in the admin layout is served to an MCP
 * client at {@code /api/mcp/{name}}, in the namespace the address names too.
 */
@QuarkusTest
class McpExportTest {

    @TestHTTPResource
    URI base;

    private final HttpClient client = HttpClient.newBuilder().cookieHandler(new CookieManager()).build();

    private HttpResponse<String> send(String method, String path, String json) throws Exception {
        return client.send(HttpRequest.newBuilder(base.resolve(path))
                .header("Content-Type", "application/json").header("Accept", "application/json")
                .timeout(Duration.ofSeconds(30))
                .method(method, json == null ? BodyPublishers.noBody() : BodyPublishers.ofString(json)).build(),
                BodyHandlers.ofString());
    }

    @Test
    void an_export_made_on_its_screen_lists_and_runs_its_tools_for_an_mcp_client() throws Exception {
        var form = send("GET", "/mcp-exports/new", null);
        var saved = send("POST", "/mcp-exports/api/save",
                "{\"name\":\"clock\",\"description\":\"\",\"tools\":[\"get_current_datetime\"],\"workspace\":\"NONE\"}");

        var listed = send("POST", "/api/mcp/clock", "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"tools/list\"}");
        var called = send("POST", "/ns/local/api/mcp/clock", "{\"jsonrpc\":\"2.0\",\"id\":2,\"method\":\"tools/call\","
                + "\"params\":{\"name\":\"get_current_datetime\",\"arguments\":{}}}");

        assertThat(form.body()).contains("\"id\":\"admin-layout\"", "nav-mcp-exports", "get_current_datetime");
        assertThat(saved.body()).contains("/api/mcp/clock");
        assertThat(listed.statusCode()).isEqualTo(200);
        assertThat(listed.headers().firstValue("Content-Type").orElse("")).startsWith("application/json");
        assertThat(listed.body()).contains("\"name\":\"get_current_datetime\"", "\"readOnlyHint\":true");
        assertThat(called.body()).contains("\"isError\":false");
    }

    @Test
    void a_notification_is_accepted_and_what_is_no_export_or_no_message_is_told_apart() throws Exception {
        send("POST", "/mcp-exports/api/save", "{\"name\":\"empty\",\"workspace\":\"NONE\"}");

        assertThat(send("POST", "/api/mcp/empty", "{\"jsonrpc\":\"2.0\",\"method\":\"notifications/initialized\"}")
                .statusCode()).isEqualTo(202);
        assertThat(send("POST", "/api/mcp/nowhere", "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"tools/list\"}")
                .statusCode()).isEqualTo(404);
        assertThat(send("POST", "/api/mcp/empty", "[1").statusCode()).isEqualTo(400);
        assertThat(send("GET", "/api/mcp/empty", null).statusCode()).isIn(404, 405);
    }
}
