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
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The application with {@code mindconnect.persistence.kind=postgres} on a database with pgvector: a vector store
 * made on its screen, the file put into it and its vectors are rows of the database, the search finds the file,
 * and the data directory gets none of it.
 */
@QuarkusTest
@TestProfile(PostgresDatabaseProfile.class)
class VectorStoreScreensOnPostgresTest {

    @TestHTTPResource
    URI base;

    @ConfigProperty(name = "test.postgres.database")
    String database;

    @ConfigProperty(name = "mindconnect.data.base-dir")
    String dataDirectory;

    private final HttpClient client = HttpClient.newBuilder().cookieHandler(new CookieManager()).build();

    private HttpResponse<String> get(String path) throws Exception {
        return client.send(HttpRequest.newBuilder(base.resolve(path)).header("Accept", "application/json")
                .timeout(Duration.ofSeconds(30)).build(), BodyHandlers.ofString());
    }

    private HttpResponse<String> post(String path, String json) throws Exception {
        return client.send(HttpRequest.newBuilder(base.resolve(path))
                .header("Content-Type", "application/json").header("Accept", "application/json")
                .timeout(Duration.ofSeconds(30)).POST(BodyPublishers.ofString(json)).build(), BodyHandlers.ofString());
    }

    private HttpResponse<String> upload(String path, String field, String fileName, String text) throws Exception {
        String boundary = "vectorStoreScreensOnPostgresTest";
        String body = "--" + boundary + "\r\n"
                + "Content-Disposition: form-data; name=\"" + field + "\"; filename=\"" + fileName + "\"\r\n"
                + "Content-Type: text/plain\r\n\r\n" + text + "\r\n--" + boundary + "--\r\n";
        return client.send(HttpRequest.newBuilder(base.resolve(path))
                .header("Content-Type", "multipart/form-data; boundary=" + boundary).header("Accept", "application/json")
                .timeout(Duration.ofSeconds(30)).POST(BodyPublishers.ofString(body)).build(), BodyHandlers.ofString());
    }

    private long count(String sql) throws Exception {
        try (Connection connection = FreshPostgresDatabase.connection(database);
             Statement statement = connection.createStatement(); ResultSet rows = statement.executeQuery(sql)) {
            rows.next();
            return rows.getLong(1);
        }
    }

    @Test
    void a_store_its_file_and_its_vectors_are_in_the_database_and_not_in_the_data_directory() throws Exception {
        assertThat(post("/admin/llm-configs", "{\"name\":\"embeddings\",\"provider\":\"LM_STUDIO\","
                + "\"model\":\"fake-model\",\"baseUrl\":\"http://unused\"}").statusCode()).isEqualTo(200);

        assertThat(post("/admin/vector-stores/stores", "{\"name\":\"handbook\"}").statusCode()).isEqualTo(200);
        var uploaded = upload("/admin/vector-stores/stores/handbook/upload", "vs-upload", "podman.txt",
                "podman is a container engine");
        assertThat(uploaded.statusCode()).as(uploaded.body()).isEqualTo(200);
        assertThat(uploaded.body()).doesNotContain("failed");

        assertThat(post("/admin/vector-stores/stores/handbook/search", "{\"query\":\"container\"}").body())
                .contains("podman.txt", "podman is a container engine");
        assertThat(get("/admin/vector-stores").body())
                .contains("Postgres (pgvector), the application's database — table mc_embedding")
                .doesNotContain("Files in ", "In memory");

        assertThat(count("select count(*) from mc_vector_store_instance where name = 'handbook'")).isEqualTo(1);
        assertThat(count("select count(*) from mc_vector_store_member where store_id = 'handbook'")).isEqualTo(1);
        assertThat(count("select count(*) from mc_embedding")).isEqualTo(1);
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
