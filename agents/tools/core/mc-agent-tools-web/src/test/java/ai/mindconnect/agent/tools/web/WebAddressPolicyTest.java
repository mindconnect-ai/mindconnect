package ai.mindconnect.agent.tools.web;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import com.sun.net.httpserver.HttpServer;
import okhttp3.OkHttpClient;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * web_read reads public pages only, unless the operator allows internal addresses: the URL comes from
 * the model, and a page it read can name the cloud's metadata service or a port of the server.
 */
class WebAddressPolicyTest {

    private HttpServer server;
    private final AtomicInteger internalHits = new AtomicInteger();

    @BeforeEach
    void serve() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/secret", exchange -> {
            internalHits.incrementAndGet();
            byte[] bytes = "<html><body>the secret</body></html>".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "text/html");
            exchange.sendResponseHeaders(200, bytes.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(bytes);
            }
        });
        // As a proxy for a public host, this server answers its page with a redirect to itself.
        server.createContext("/start", exchange -> {
            exchange.getResponseHeaders().add("Location", url("/secret"));
            exchange.sendResponseHeaders(302, -1);
            exchange.close();
        });
        server.start();
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    private String url(String path) {
        return "http://127.0.0.1:" + server.getAddress().getPort() + path;
    }

    private static WebReadTool tool(OkHttpClient client, boolean internalAddresses) {
        return new WebReadTool(client, new HtmlTextReader(), internalAddresses);
    }

    @Test
    void loopback_is_refused_by_default_and_read_when_allowed() {
        assertThat(tool(new OkHttpClient(), false).execute(Map.of("url", url("/secret"))))
                .startsWith("Error: " + url("/secret") + " leads to 127.0.0.1, an internal address");
        assertThat(internalHits).hasValue(0);

        assertThat(tool(new OkHttpClient(), true).execute(Map.of("url", url("/secret")))).contains("the secret");
    }

    @Test
    void private_link_local_and_ipv6_internal_addresses_are_refused() {
        for (String internal : new String[]{"http://10.1.2.3/", "http://192.168.1.1/admin", "http://172.16.0.1/",
                "http://169.254.169.254/latest/meta-data/", "http://[::1]:8080/", "http://[fd00::1]/",
                "http://0.0.0.0:5432/", "https://localhost/"}) {
            assertThat(tool(new OkHttpClient(), false).execute(Map.of("url", internal))).as(internal)
                    .startsWith("Error: " + internal + " leads to ").contains("an internal address");
        }
    }

    @Test
    void only_http_and_https_are_read() {
        assertThat(WebAddressPolicy.refusal("file:///etc/passwd"))
                .hasValue("Error: only http and https URLs can be read, not file:///etc/passwd.");
        assertThat(WebAddressPolicy.refusal("ftp://example.com/file")).isPresent();
        assertThat(WebAddressPolicy.refusal("https://93.184.215.14/")).isEmpty();
    }

    @Test
    void a_redirect_to_an_internal_address_is_refused_before_it_is_followed() {
        // The page of a host that does not resolve here, reached through this server as a proxy:
        // the first hop passes, the redirect to loopback does not.
        OkHttpClient viaProxy = new OkHttpClient.Builder()
                .proxy(new Proxy(Proxy.Type.HTTP, server.getAddress())).build();

        String out = tool(viaProxy, false).execute(Map.of("url", "http://public.example/start"));

        assertThat(out).startsWith("Error: " + url("/secret") + " leads to 127.0.0.1, an internal address");
        assertThat(internalHits).hasValue(0);
    }
}
