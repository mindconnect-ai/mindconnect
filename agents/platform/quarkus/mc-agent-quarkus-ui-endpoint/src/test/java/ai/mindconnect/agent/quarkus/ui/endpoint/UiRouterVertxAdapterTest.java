package ai.mindconnect.agent.quarkus.ui.endpoint;

import ai.mindconnect.ui.endpoint.UiResponse;
import ai.mindconnect.ui.endpoint.UiRoute;
import ai.mindconnect.ui.endpoint.UiRouter;
import ai.mindconnect.ui.endpoint.UiUploadedFile;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.vertx.core.Vertx;
import io.vertx.core.http.HttpServer;
import io.vertx.ext.web.Router;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.CookieManager;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

class UiRouterVertxAdapterTest {

    private static final ThreadLocal<String> BOUND = new ThreadLocal<>();

    @TempDir
    Path uploads;

    private final UiRouter router = new UiRouter();
    private final List<VertxUiInterceptor> interceptors = new ArrayList<>();
    private Vertx vertx;
    private HttpServer server;
    private final HttpClient client = HttpClient.newBuilder().cookieHandler(new CookieManager()).build();

    @BeforeEach
    void routes() {
        router.handle(UiRoute.get("/hello/{name}"), request ->
                UiResponse.text("Hello " + request.path("name") + " " + request.query("greeting", "")));
        router.handle(UiRoute.get("/json"), request -> UiResponse.json(Map.of("answer", 42)));
        router.handle(UiRoute.get("/count"), request -> {
            int count = request.session().get("count") == null ? 1 : request.session().<Integer>get("count") + 1;
            request.session().put("count", count);
            return UiResponse.text(String.valueOf(count));
        });
        router.handle(UiRoute.post("/form"), request -> UiResponse.text(request.form().toString()));
        router.handle(UiRoute.delete("/thing/{id}"), request -> UiResponse.text("deleted " + request.path("id")));
        router.handle(UiRoute.post("/echo"), request -> UiResponse.json(request.body(Map.class)));
        router.handle(UiRoute.post("/upload"), request -> {
            UiUploadedFile file = request.requireUploads("file").get(0);
            try (var in = file.content().open()) {
                return UiResponse.text(file.name() + ":" + new String(in.readAllBytes(), StandardCharsets.UTF_8)
                        + ":" + request.fields("note"));
            }
        });
        router.handle(UiRoute.get("/file"), request -> UiResponse.file("r\u00e9sum\u00e9.txt", "text/plain",
                out -> out.write("content".getBytes(StandardCharsets.UTF_8))));
        router.handle(UiRoute.get("/go"), request -> UiResponse.navigate("/hello/x"));
        router.handle(UiRoute.get("/header"), request -> UiResponse.done().withHeader("X-Own", "yes")
                .withCookie("own", "1", Duration.ofMinutes(1)));
        router.handle(UiRoute.get("/bound"), request -> UiResponse.text(String.valueOf(BOUND.get())));
        router.handle(UiRoute.get("/stream"), request -> UiResponse.stream("channel", null, null, sink -> {
            sink.send("greeting", "hello");
            sink.close();
        }));
        router.handle(UiRoute.get("/boom"), request -> {
            throw new IllegalStateException("boom");
        });
    }

    private URI start(long maxBodySize) throws Exception {
        vertx = Vertx.vertx();
        Router http = Router.router(vertx);
        new UiRouterVertxAdapter(router, new ObjectMapper(), List.of(), interceptors, maxBodySize, uploads)
                .mountOn(vertx, http);
        http.get("/other").handler(context -> context.response().end("other"));
        server = vertx.createHttpServer().requestHandler(http).listen(0, "127.0.0.1")
                .toCompletionStage().toCompletableFuture().get(10, TimeUnit.SECONDS);
        return URI.create("http://127.0.0.1:" + server.actualPort());
    }

    @AfterEach
    void stop() throws Exception {
        if (vertx != null) vertx.close().toCompletionStage().toCompletableFuture().get(10, TimeUnit.SECONDS);
    }

    private HttpResponse<String> get(URI base, String path) throws Exception {
        return client.send(HttpRequest.newBuilder(base.resolve(path)).build(), BodyHandlers.ofString());
    }

    private HttpResponse<String> post(URI base, String path, String contentType, String body) throws Exception {
        return client.send(HttpRequest.newBuilder(base.resolve(path)).header("Content-Type", contentType)
                .POST(BodyPublishers.ofString(body)).build(), BodyHandlers.ofString());
    }

    @Test
    void a_route_answers_with_its_path_and_query_values() throws Exception {
        var response = get(start(-1), "/hello/world?greeting=there");

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body()).isEqualTo("Hello world there");
        assertThat(response.headers().firstValue("Content-Type")).hasValue("text/plain; charset=utf-8");
    }

    @Test
    void a_call_without_a_route_is_left_to_the_hosts_other_routes() throws Exception {
        URI base = start(-1);

        assertThat(get(base, "/other").body()).isEqualTo("other");
        assertThat(get(base, "/nothing").statusCode()).isEqualTo(404);
    }

    @Test
    void json_is_written_with_the_given_mapper() throws Exception {
        var response = get(start(-1), "/json");

        assertThat(response.body()).isEqualTo("{\"answer\":42}");
        assertThat(response.headers().firstValue("Content-Type")).hasValue("application/json");
    }

    @Test
    void the_session_keeps_its_values_and_a_call_without_state_sets_no_cookie() throws Exception {
        URI base = start(-1);

        assertThat(get(base, "/json").headers().firstValue("Set-Cookie")).isEmpty();
        assertThat(get(base, "/count").body()).isEqualTo("1");
        assertThat(get(base, "/count").body()).isEqualTo("2");
    }

    @Test
    void a_form_arrives_as_fields_together_with_the_query() throws Exception {
        var response = post(start(-1), "/form?q=1", "application/x-www-form-urlencoded", "a=b&name=J%C3%BCrgen");

        assertThat(response.body()).isEqualTo("{q=1, a=b, name=J\u00fcrgen}");
    }

    @Test
    void a_form_names_the_verb_it_means() throws Exception {
        var response = post(start(-1), "/thing/7", "application/x-www-form-urlencoded", "_method=delete");

        assertThat(response.body()).isEqualTo("deleted 7");
    }

    @Test
    void a_json_body_is_read_as_the_asked_type() throws Exception {
        var response = post(start(-1), "/echo", "application/json", "{\"a\":1}");

        assertThat(response.body()).isEqualTo("{\"a\":1}");
    }

    @Test
    void an_upload_arrives_with_its_fields_and_content() throws Exception {
        String body = "--b\r\nContent-Disposition: form-data; name=\"note\"\r\n\r\nhi\r\n"
                + "--b\r\nContent-Disposition: form-data; name=\"file\"; filename=\"a.txt\"\r\n"
                + "Content-Type: text/plain\r\n\r\nfile content\r\n--b--\r\n";

        var response = post(start(-1), "/upload", "multipart/form-data; boundary=b", body);

        assertThat(response.body()).isEqualTo("a.txt:file content:[hi]");
    }

    @Test
    void a_body_above_the_limit_reaches_its_endpoint_as_too_large() throws Exception {
        var response = post(start(10), "/form", "application/x-www-form-urlencoded", "a=" + "x".repeat(100));

        assertThat(response.statusCode()).isEqualTo(413);
        assertThat(response.body()).contains("larger than the 10 bytes");
    }

    @Test
    void a_file_is_sent_with_its_name_and_type() throws Exception {
        var response = get(start(-1), "/file");

        assertThat(response.body()).isEqualTo("content");
        assertThat(response.headers().firstValue("Content-Disposition"))
                .hasValue("attachment; filename*=UTF-8''r%C3%A9sum%C3%A9.txt");
        assertThat(response.headers().firstValue("X-Content-Type-Options")).hasValue("nosniff");
    }

    @Test
    void navigating_is_a_redirect_and_the_endpoints_headers_and_cookies_are_sent() throws Exception {
        URI base = start(-1);

        var moved = get(base, "/go");
        var own = get(base, "/header");

        assertThat(moved.statusCode()).isEqualTo(303);
        assertThat(moved.headers().firstValue("Location")).hasValue("/hello/x");
        assertThat(own.statusCode()).isEqualTo(204);
        assertThat(own.headers().firstValue("X-Own")).hasValue("yes");
        assertThat(own.headers().firstValue("Set-Cookie")).hasValue("own=1; Path=/; Max-Age=60; HttpOnly; SameSite=Lax");
    }

    @Test
    void an_interceptor_stands_around_the_call_on_its_thread_or_answers_itself() throws Exception {
        interceptors.add((context, call) -> {
            if (context.request().getHeader("X-Refuse") != null) {
                context.response().setStatusCode(403).end();
                return;
            }
            BOUND.set("bound");
            try {
                call.proceed();
            } finally {
                BOUND.remove();
            }
        });
        URI base = start(-1);

        assertThat(get(base, "/bound").body()).isEqualTo("bound");
        assertThat(client.send(HttpRequest.newBuilder(base.resolve("/bound")).header("X-Refuse", "1").build(),
                BodyHandlers.ofString()).statusCode()).isEqualTo(403);
    }

    @Test
    void a_stream_sends_its_events_and_ends_when_the_sink_closes() throws Exception {
        var response = client.send(HttpRequest.newBuilder(start(-1).resolve("/stream")).build(),
                BodyHandlers.ofInputStream());

        assertThat(response.headers().firstValue("Content-Type")).hasValue("text/event-stream");
        assertThat(response.headers().firstValue("Sui-Stream-Channel")).hasValue("channel");
        try (var lines = new BufferedReader(new InputStreamReader(response.body(), StandardCharsets.UTF_8))) {
            assertThat(lines.lines().toList()).containsSequence("event: greeting", "data: hello");
        }
    }

    @Test
    void an_endpoint_that_throws_is_answered_as_a_server_error() throws Exception {
        assertThat(get(start(-1), "/boom").statusCode()).isEqualTo(500);
    }
}
