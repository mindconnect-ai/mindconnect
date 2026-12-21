package ai.mindconnect.agent.admin;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolOutput;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.scope.ThreadBoundScopeSupplier;
import ai.mindconnect.agent.tool.domain.ToolCallScope;
import ai.mindconnect.agent.tool.domain.ToolRequest;
import ai.mindconnect.agent.tool.port.out.ToolRegistry;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import com.icegreen.greenmail.util.GreenMail;
import com.icegreen.greenmail.util.GreenMailUtil;
import com.icegreen.greenmail.util.ServerSetup;
import com.icegreen.greenmail.util.ServerSetupTest;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.CookieManager;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.nio.file.Files;
import java.time.Duration;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The mail and calendar tools in the application: they are listed, the profile offers a mailbox and a CalDAV
 * account, and a mailbox attached there — on a mail server in this process — passes its test and is what
 * {@code mail_list} reads for that user.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "mindconnect.encryption.secret-key=test-key-32-characters-long-abcd",
        "mindconnect.auth.enabled=false",
        "server.address=127.0.0.1"
})
class MailAndCalendarToolsTest {

    private static final String ADDRESS = "alice@example.com";
    private static final String PASSWORD = "alices-password";
    private static final UserId DEVELOPMENT_USER = UserId.of("mc_user");

    private static final GreenMail MAIL_SERVER = new GreenMail(ServerSetup.dynamicPort(ServerSetupTest.SMTP_IMAP));

    @DynamicPropertySource
    static void temporaryDataDirectory(DynamicPropertyRegistry registry) {
        try {
            var directory = Files.createTempDirectory("mc-mail-tools-test");
            registry.add("mindconnect.data.base-dir", directory::toString);
            registry.add("mindconnect.tools.base-dir", directory::toString);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @LocalServerPort
    int port;

    @Autowired
    LocalManagementRuntime runtime;

    @Autowired
    ThreadBoundScopeSupplier scope;

    private final HttpClient client = HttpClient.newBuilder().cookieHandler(new CookieManager()).build();

    @BeforeAll
    static void startTheMailServer() {
        MAIL_SERVER.start();
        MAIL_SERVER.setUser(ADDRESS, ADDRESS, PASSWORD);
        GreenMailUtil.sendTextEmail(ADDRESS, "bob@example.com", "Lunch on Friday", "Shall we go to the harbour?",
                MAIL_SERVER.getSmtp().getServerSetup());
    }

    @AfterAll
    static void stopTheMailServer() {
        MAIL_SERVER.stop();
    }

    private HttpResponse<String> get(String path) throws Exception {
        return client.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path)).header("Accept", "application/json")
                .timeout(Duration.ofSeconds(30)).build(), BodyHandlers.ofString());
    }

    private HttpResponse<String> post(String path, String json) throws Exception {
        return client.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .header("Content-Type", "application/json").header("Accept", "application/json")
                .timeout(Duration.ofSeconds(30)).POST(BodyPublishers.ofString(json)).build(), BodyHandlers.ofString());
    }

    @Test
    void the_tools_are_listed_and_the_profile_offers_both_accounts() throws Exception {
        assertThat(get("/admin/tools").body()).contains("\"mail_list\"", "\"mail_read\"", "\"mail_send\"",
                "\"calendar_events\"", "\"calendar_create\"");
        assertThat(get("/admin/profile").body())
                .contains("/admin/connections/email/new", "/admin/connections/caldav/new");
    }

    @Test
    void a_mailbox_attached_in_the_profile_passes_its_test_and_is_read_by_mail_list() throws Exception {
        var attached = post("/admin/connections/add/email", "{\"label\":\"Work\",\"host\":\"127.0.0.1\",\"port\":\""
                + MAIL_SERVER.getImap().getPort() + "\",\"ssl\":\"false\",\"protocol\":\"imap\",\"user\":\"" + ADDRESS
                + "\",\"password\":\"" + PASSWORD + "\"}");
        assertThat(attached.body()).contains("Signed in to 127.0.0.1 as " + ADDRESS, "INBOX holds 1 message")
                .doesNotContain(PASSWORD);

        Matcher id = Pattern.compile("[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}").matcher(attached.body());
        assertThat(id.find()).as("the card names the connection: %s", attached.body()).isTrue();
        assertThat(post("/admin/connections/" + id.group() + "/test", "{}").body())
                .contains("\"level\":\"SUCCESS\"", "Signed in to 127.0.0.1 as " + ADDRESS);

        String listed = scope.callIn(Scope.of(Scope.local().namespace(), DEVELOPMENT_USER), () -> {
            Tool mailList = runtime.get(ToolRegistry.class).resolve(ToolRequest.of(ToolBinding.of("mail_list"))
                    .withCaller(ToolCallScope.ofSession(DEVELOPMENT_USER, SessionId.random()))).orElseThrow();
            return ((ToolOutput.Completed) mailList.execute(ToolCall.of("call-1", "mail_list", Map.of()))).text();
        });
        assertThat(listed).contains("Lunch on Friday", "bob@example.com");
    }
}
