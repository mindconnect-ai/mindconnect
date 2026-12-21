package ai.mindconnect.agent.quarkus.admin.app;

import io.quarkus.test.common.http.TestHTTPResource;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.junit.jupiter.api.Test;

import java.net.CookieManager;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.Duration;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The application with {@code mindconnect.persistence.kind=postgres}: the seeds, a workflow made on its screen and
 * a kept run are rows of the database, and the data directory gets none of them.
 */
@QuarkusTest
@TestProfile(PostgresPersistenceProfile.class)
class WorkflowScreensOnPostgresTest {

    @TestHTTPResource
    URI base;

    @ConfigProperty(name = "test.postgres.schema")
    String schema;

    @ConfigProperty(name = "mindconnect.data.base-dir")
    String dataDirectory;

    private final HttpClient client = HttpClient.newBuilder().cookieHandler(new CookieManager()).build();

    private HttpResponse<String> get(String path, String accept) throws Exception {
        return client.send(HttpRequest.newBuilder(base.resolve(path)).header("Accept", accept)
                .timeout(Duration.ofSeconds(30)).build(), BodyHandlers.ofString());
    }

    private HttpResponse<String> post(String path, String json) throws Exception {
        return client.send(HttpRequest.newBuilder(base.resolve(path))
                .header("Content-Type", "application/json").header("Accept", "application/json")
                .timeout(Duration.ofSeconds(30)).POST(BodyPublishers.ofString(json)).build(), BodyHandlers.ofString());
    }

    private long count(String sql) throws Exception {
        try (Connection connection = FreshPostgresSchema.connection(); Statement statement = connection.createStatement();
             ResultSet rows = statement.executeQuery(sql.replace("{schema}", schema))) {
            rows.next();
            return rows.getLong(1);
        }
    }

    @Test
    void the_seeds_a_new_workflow_and_a_kept_run_are_in_the_database_and_not_in_the_data_directory() throws Exception {
        assertThat(get("/workflow-admin", "application/json").body()).contains("hello", "word-to-markdown");
        assertThat(get("/admin/agents", "application/json").body()).contains("default-chat");

        assertThat(post("/workflow-admin/create", "{\"name\":\"invoices\"}").statusCode()).isEqualTo(200);
        assertThat(get("/workflow-admin/invoices", "application/json").statusCode()).isEqualTo(200);

        var livePage = post("/workflow-admin/hello/run/start", "{\"name\":\"Postgres\",\"__persist\":true}");
        Matcher stream = Pattern.compile("/workflow-admin/hello/run/live/[0-9a-f]{12}/stream").matcher(livePage.body());
        assertThat(stream.find()).as("the live page names its stream: %s", livePage.body()).isTrue();
        assertThat(get(stream.group(), "text/event-stream").body()).contains("Success", "Hello Postgres!");
        assertThat(get("/workflow-admin/hello", "application/json").body()).contains("/workflow-admin/hello/instance/");

        assertThat(count("select count(*) from {schema}.mc_workflow where id = 'invoices'")).isEqualTo(1);
        assertThat(count("select count(*) from {schema}.mc_workflow where id = 'hello'")).isEqualTo(1);
        assertThat(count("select count(*) from {schema}.mc_workflow_instance")).isEqualTo(1);
        assertThat(count("select count(*) from {schema}.mc_managed_agent")).isPositive();
        assertThat(filesIn(Path.of(dataDirectory))).as("what the data directory holds under Postgres").isEmpty();
    }

    private static List<Path> filesIn(Path directory) throws Exception {
        if (!Files.exists(directory)) {
            return List.of();
        }
        try (Stream<Path> files = Files.walk(directory)) {
            return files.filter(Files::isRegularFile).toList();
        }
    }
}
