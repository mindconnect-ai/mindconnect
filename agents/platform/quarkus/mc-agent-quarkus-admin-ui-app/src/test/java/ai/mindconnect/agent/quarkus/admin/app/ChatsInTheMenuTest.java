package ai.mindconnect.agent.quarkus.admin.app;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.chat.ui.ChatUi;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.scope.ThreadBoundScopeSupplier;
import ai.mindconnect.ui.endpoint.UiSession;
import io.quarkus.test.common.http.TestHTTPResource;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import org.junit.jupiter.api.Test;

import java.net.CookieManager;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse.BodyHandlers;
import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The side navigation of every admin page lists the chats of the user being answered, with the entry that starts
 * a new one, and nobody else's.
 */
@QuarkusTest
class ChatsInTheMenuTest {

    private static final UserId DEVELOPMENT_USER = UserId.of("mc_user");
    private static final UserId SOMEONE_ELSE = UserId.of("someone-else");

    @TestHTTPResource
    URI base;

    @Inject
    LocalManagementRuntime runtime;

    @Inject
    ChatUi chatUi;

    @Inject
    ThreadBoundScopeSupplier scope;

    private final HttpClient client = HttpClient.newBuilder().cookieHandler(new CookieManager()).build();

    @Test
    void ones_own_chat_is_in_the_menu_of_the_next_admin_page_and_someone_elses_is_not() throws Exception {
        assertThat(client.send(HttpRequest.newBuilder(base.resolve("/chat/sessions"))
                .header("Content-Type", "application/json").header("Accept", "application/json")
                .timeout(Duration.ofSeconds(30)).POST(BodyPublishers.ofString("{}")).build(), BodyHandlers.ofString())
                .statusCode()).isEqualTo(200);
        scope.callIn(Scope.of(Scope.local().namespace(), SOMEONE_ELSE),
                () -> chatUi.chatSessionUiService().createSession(SOMEONE_ELSE, UiSession.inMemory()));

        String adminPage = client.send(HttpRequest.newBuilder(base.resolve("/admin/profile"))
                .header("Accept", "application/json").timeout(Duration.ofSeconds(30)).build(), BodyHandlers.ofString())
                .body();

        assertThat(chatsOf(DEVELOPMENT_USER)).isNotEmpty().allSatisfy(chat -> assertThat(adminPage).contains(chat));
        assertThat(chatsOf(SOMEONE_ELSE)).isNotEmpty().allSatisfy(chat -> assertThat(adminPage).doesNotContain(chat));
        assertThat(adminPage).contains("New chat");
    }

    @Test
    void a_chat_started_while_a_page_is_open_reaches_its_menu_over_the_pages_stream() throws Exception {
        var frames = new java.util.concurrent.LinkedBlockingQueue<String>();
        var streaming = client.sendAsync(HttpRequest.newBuilder(base.resolve("/admin/stream"))
                .header("Accept", "text/event-stream").build(), BodyHandlers.ofLines())
                .thenAccept(response -> response.body().forEach(frames::add));
        try {
            assertThat(frames.poll(30, java.util.concurrent.TimeUnit.SECONDS)).as("the stream is open").isNotNull();

            // The first frame is sent before the stream's participants listen: a chat started in between is not told.
            String chat = null;
            String menu = null;
            long deadline = System.currentTimeMillis() + 30_000;
            while (menu == null && System.currentTimeMillis() < deadline) {
                chat = startedElsewhere();
                long patient = System.currentTimeMillis() + 3_000;
                while (menu == null && System.currentTimeMillis() < patient) {
                    String line = frames.poll(200, java.util.concurrent.TimeUnit.MILLISECONDS);
                    if (line != null && line.startsWith("data:") && line.contains("\"targetId\":\"nav-chat\"")
                            && line.contains(chat)) {
                        menu = line;
                    }
                }
            }
            assertThat(menu).as("one patch that replaces the Chat entry of the menu").isNotNull()
                    .contains("/chat/sessions/" + chat, "New chat", "\"badge\":\"new\"");
        } finally {
            streaming.cancel(true);
        }
    }

    private String startedElsewhere() throws Exception {
        return scope.callIn(Scope.of(Scope.local().namespace(), DEVELOPMENT_USER),
                () -> runtime.sessionManagement().createSession(ai.mindconnect.agent.session.domain.SessionSpec.of(
                        DEVELOPMENT_USER, ai.mindconnect.agent.loop.domain.AgentDefinition.of("helper", "any")
                                .withDescription("Helps.").withInstructions("You help."))).id().value());
    }

    private List<String> chatsOf(UserId user) throws Exception {
        return scope.callIn(Scope.local(), () -> runtime.sessionManagement().getSessions(user).stream()
                .filter(session -> ManagedSession.CHAT.equals(session.type()))
                .map(session -> "/chat/sessions/" + session.id().value()).toList());
    }
}
