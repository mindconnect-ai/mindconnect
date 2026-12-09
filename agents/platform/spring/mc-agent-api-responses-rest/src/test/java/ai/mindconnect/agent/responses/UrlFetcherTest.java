package ai.mindconnect.agent.responses;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** A URL in a request reaches public hosts only, redirects included, unless the operator lists the host. */
class UrlFetcherTest {

    private HttpServer server;

    @AfterEach
    void stop() {
        if (server != null) server.stop(0);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "http://127.0.0.1/x.pdf", "http://127.1.2.3/x.pdf", "http://10.1.2.3/x.pdf", "http://172.16.0.1/x.pdf",
            "http://192.168.1.1/x.pdf", "http://169.254.169.254/latest/meta-data/", "http://100.64.0.1/x",
            "http://0.0.0.0/x", "http://[::1]/x.pdf", "http://[fc00::1]/x", "http://[fd12:3456::1]/x",
            "http://[fe80::1]/x", "http://[::ffff:127.0.0.1]/x", "http://[::ffff:10.0.0.1]/x",
            "http://[64:ff9b::a9fe:a9fe]/x", "http://[2002:a00:1::]/x", "https://224.0.0.1/x"})
    void a_url_on_a_non_public_address_is_refused(String url) {
        assertThatThrownBy(() -> UrlFetcher.publicOnly().fetch(url))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("not a public address")
                .hasMessageContaining("mindconnect.responses.fetch.allowed-hosts");
    }

    @Test
    void a_host_with_one_private_address_among_public_ones_is_refused() {
        UrlFetcher fetcher = new UrlFetcher(Set.of(), host -> new InetAddress[]{
                InetAddress.getByName("93.184.216.34"), InetAddress.getByName("10.0.0.5")});

        assertThatThrownBy(() -> fetcher.check(java.net.URI.create("https://mixed.example/x")))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("not a public address");
    }

    @Test
    void public_addresses_pass_the_check() throws Exception {
        assertThat(UrlFetcher.isPublic(InetAddress.getByName("93.184.216.34"))).isTrue();
        assertThat(UrlFetcher.isPublic(InetAddress.getByName("2606:2800:220:1:248:1893:25c8:1946"))).isTrue();
        assertThat(UrlFetcher.isPublic(InetAddress.getByName("172.32.0.1"))).isTrue();
    }

    @Test
    void only_http_and_https_are_fetched() {
        assertThatThrownBy(() -> UrlFetcher.publicOnly().fetch("file:///etc/passwd"))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("http(s)");
        assertThatThrownBy(() -> UrlFetcher.publicOnly().fetch("ftp://example.com/x"))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("http(s)");
    }

    @Test
    void a_listed_host_is_fetched_and_a_redirect_from_it_to_an_unlisted_one_is_refused() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        int port = server.getAddress().getPort();
        server.createContext("/doc.txt", exchange -> answer(exchange, 200, "hello", null));
        server.createContext("/to-metadata", exchange ->
                answer(exchange, 302, "", "http://169.254.169.254/latest/meta-data/"));
        server.createContext("/to-localhost", exchange ->
                answer(exchange, 301, "", "http://localhost:" + port + "/doc.txt"));
        server.createContext("/to-doc", exchange -> answer(exchange, 307, "", "/doc.txt"));
        server.start();
        UrlFetcher fetcher = UrlFetcher.allowing(Set.of("127.0.0.1"));
        String base = "http://127.0.0.1:" + port;

        UrlFetcher.Fetched fetched = fetcher.fetch(base + "/doc.txt");
        assertThat(new String(fetched.body(), StandardCharsets.UTF_8)).isEqualTo("hello");
        assertThat(fetched.mediaType()).contains("text/plain");
        assertThat(fetcher.fetch(base + "/to-doc").body()).asString(StandardCharsets.UTF_8).isEqualTo("hello");
        assertThatThrownBy(() -> fetcher.fetch(base + "/to-metadata"))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("169.254.169.254");
        assertThatThrownBy(() -> fetcher.fetch(base + "/to-localhost"))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("not a public address");
        assertThatThrownBy(() -> UrlFetcher.publicOnly().fetch(base + "/doc.txt"))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("not a public address");
    }

    @Test
    void the_mapper_answers_a_private_image_url_with_a_bad_request() throws Exception {
        ObjectMapper json = new ObjectMapper();
        ResponsesMapper mapper = new ResponsesMapper(json, UrlFetcher.publicOnly());

        assertThatThrownBy(() -> mapper.toItems(json.readTree("""
                [{"role":"user","content":[{"type":"input_image","image_url":"http://169.254.169.254/x.png"}]}]
                """))).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void the_host_list_is_read_comma_separated() {
        assertThat(UrlFetcher.hosts(" docs.internal, ,10.0.0.5 ")).containsExactlyInAnyOrder("docs.internal", "10.0.0.5");
        assertThat(UrlFetcher.hosts("")).isEmpty();
        assertThat(UrlFetcher.hosts(null)).isEmpty();
    }

    private static void answer(com.sun.net.httpserver.HttpExchange exchange, int status, String body, String location)
            throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        if (location != null) exchange.getResponseHeaders().add("Location", location);
        exchange.getResponseHeaders().add("Content-Type", "text/plain; charset=utf-8");
        exchange.sendResponseHeaders(status, bytes.length == 0 ? -1 : bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }
}
