package ai.mindconnect.agent.tools.browser;

import java.util.Map;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The browser reads public http and https pages only, by default: no {@code file:} path of the
 * server, no loopback, private or link-local address. Refused before a browser starts.
 */
class WebReadBrowserToolAddressTest {

    private final WebReadBrowserTool tool = new WebReadBrowserTool(false);

    @Test
    void a_file_url_is_refused() {
        assertThat(tool.execute(Map.of("url", "file:///etc/passwd")))
                .isEqualTo("Error: only http and https URLs can be read, not file:///etc/passwd.");
        assertThat(tool.execute(Map.of("url", "FILE:///etc/hosts"))).startsWith("Error: only http and https");
    }

    @Test
    void loopback_private_and_link_local_addresses_are_refused() {
        for (String internal : new String[]{"http://127.0.0.1:9/", "http://localhost/", "http://10.0.0.8/",
                "http://192.168.0.1/", "http://169.254.169.254/latest/meta-data/", "http://[::1]/"}) {
            assertThat(tool.execute(Map.of("url", internal))).as(internal)
                    .startsWith("Error: " + internal + " leads to ").contains("an internal address");
        }
    }
}
