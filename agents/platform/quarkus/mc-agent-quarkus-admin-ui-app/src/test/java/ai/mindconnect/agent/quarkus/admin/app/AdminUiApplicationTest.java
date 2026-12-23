package ai.mindconnect.agent.quarkus.admin.app;

import io.quarkus.test.common.http.TestHTTPResource;
import io.quarkus.test.junit.QuarkusTest;
import org.junit.jupiter.api.Test;

import java.net.CookieManager;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;

import static org.assertj.core.api.Assertions.assertThat;

/** The application as a browser meets it: started whole, on a data directory of its own. */
@QuarkusTest
class AdminUiApplicationTest {

    @TestHTTPResource
    URI base;

    private final HttpClient client = HttpClient.newBuilder().cookieHandler(new CookieManager()).build();

    private HttpResponse<String> get(String path, String accept) throws Exception {
        return client.send(HttpRequest.newBuilder(base.resolve(path)).header("Accept", accept).build(),
                BodyHandlers.ofString());
    }

    @Test
    void the_agents_screen_lists_the_seeded_agents_in_the_configured_namespace() throws Exception {
        var response = get("/admin/agents", "application/json");

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.headers().firstValue("Content-Type")).hasValue("application/json");
        assertThat(response.headers().firstValue("X-Mindconnect-Namespace")).hasValue("local");
        assertThat(response.body()).contains("default-chat");
    }

    @Test
    void a_browser_loading_a_screen_gets_the_shell_that_boots_it() throws Exception {
        var response = get("/admin/agents", "text/html");

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.headers().firstValue("Content-Type")).hasValue("text/html; charset=utf-8");
        assertThat(response.body()).contains("<title>Mindconnect Agent Runtime</title>", "/js/app.js", "/sui/sui.css");
    }

    @Test
    void the_shells_assets_are_served_from_the_jars_that_ship_them() throws Exception {
        for (String asset : new String[] {"/css/app.css", "/js/app.js", "/js/chat-ui.js", "/sui/sui.css",
                "/img/logo.svg", "/sui-ext/workflow/workflow-diagram.css", "/sui/assets", "/sui/assets.js"}) {
            assertThat(get(asset, "*/*").statusCode()).as(asset).isEqualTo(200);
        }
        assertThat(get("/sui/assets.js", "*/*").body()).contains("/sui-ext/markdown/extension.js");
    }

    @Test
    void an_address_names_its_namespace_and_an_unknown_one_is_refused() throws Exception {
        var named = get("/ns/local/admin/skills?unused=1", "application/json");
        var unknown = get("/ns/nowhere/admin/skills", "application/json");

        assertThat(named.statusCode()).isEqualTo(200);
        assertThat(named.headers().firstValue("X-Mindconnect-Namespace")).hasValue("local");
        assertThat(get("/ns/local/css/app.css", "*/*").statusCode()).isEqualTo(200);
        assertThat(unknown.statusCode()).isEqualTo(403);
    }

    @Test
    void a_screen_takes_what_its_form_sends() throws Exception {
        var response = client.send(HttpRequest.newBuilder(base.resolve("/admin/skills/search"))
                .header("Content-Type", "application/json").header("Accept", "application/json")
                .POST(BodyPublishers.ofString("{\"q\":\"pptx\"}")).build(), BodyHandlers.ofString());

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body()).contains("pptx-builder").doesNotContain("pull-request-review");
    }

    @Test
    void the_chat_screen_is_served_for_the_dev_user() throws Exception {
        assertThat(get("/chat", "application/json").statusCode()).isEqualTo(200);
        assertThat(get("/admin/profile", "application/json").body()).contains("mc_user");
    }

    @Test
    void the_start_page_leads_to_a_screen_and_an_unknown_address_is_not_found() throws Exception {
        assertThat(get("/", "text/html").statusCode()).isEqualTo(303);
        assertThat(get("/admin/no-such-screen", "application/json").statusCode()).isEqualTo(404);
    }
}
