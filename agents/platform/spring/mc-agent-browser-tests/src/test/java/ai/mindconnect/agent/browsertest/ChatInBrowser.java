package ai.mindconnect.agent.browsertest;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import org.junit.jupiter.api.extension.RegisterExtension;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.options.AriaRole;

/**
 * A smoke test that looks at the chat page in a browser: the running application of
 * {@link RunningApplication}, the page of a session opened in headless Chromium, and the parts of the page
 * a test waits for. Everything a test waits on is a visible state with a time limit, never a pause.
 */
abstract class ChatInBrowser extends RunningApplication {

    @RegisterExtension
    static final ChatBrowser BROWSER = new ChatBrowser();

    Page page() {
        return BROWSER.page();
    }

    String chatUrl(String sessionId) {
        return "http://127.0.0.1:" + port + "/chat/sessions/" + sessionId;
    }

    /** Opens the session's chat page and waits until its composer is drawn. */
    void open(String sessionId) {
        page().navigate(chatUrl(sessionId));
        assertThat(composer()).isVisible();
    }

    void reload() {
        page().reload();
        assertThat(composer()).isVisible();
    }

    /** Types the message into the composer and sends it, as a user does. */
    void send(String message) {
        composer().locator("textarea").fill(message);
        sendButton().click();
    }

    Locator composer() {
        return page().locator("form.chat-form");
    }

    Locator sendButton() {
        return composer().locator("[data-action=send]");
    }

    Locator stopButton() {
        return composer().locator("[data-action=stop]");
    }

    /** The bubble that stands in for the assistant until its first word. */
    Locator typing() {
        return page().locator(".chat-typing-row");
    }

    Locator approvalCards() {
        return page().locator("li[id^=approval-call]");
    }

    /** The task cards whose header contains the text: {@code "smoke_wait — running"}, {@code "✓ smoke_wait"}. */
    Locator toolCard(String header) {
        return page().locator("li summary.sui-activity-summary").filter(new Locator.FilterOptions().setHasText(header));
    }

    Locator botMessage(String text) {
        return page().locator(".bot-message").filter(new Locator.FilterOptions().setHasText(text));
    }

    /** The header's count of the task queue: "idle", "1 running", "1 running · 1 waiting". */
    Locator taskCount() {
        return page().locator("#task-monitor-count");
    }

    Locator button(String name) {
        return page().getByRole(AriaRole.BUTTON, new Page.GetByRoleOptions().setName(name).setExact(true));
    }

    /** Clicks a button of the first open approval card: "Allow once", "Allow for this session", "Reject". */
    void answerFirstCard(String answer) {
        approvalCards().first().getByRole(AriaRole.BUTTON, new Locator.GetByRoleOptions().setName(answer)
                .setExact(true)).click();
    }

    /** The composer takes a message again: Send, no Stop, no typing bubble. */
    void assertIdle() {
        assertThat(composer()).not().hasClass(Pattern.compile(".*chat-form--streaming.*"));
        assertThat(sendButton()).isEnabled();
        assertThat(stopButton()).hasCount(0);
        assertThat(typing()).hasCount(0);
    }

    /** A new agent with these tools; a call of {@code asking} has to be approved first. */
    String agentAsking(String name, String asking, String... tool) {
        String agentId = api.createAgent(name);
        List<Map<String, Object>> tools = new ArrayList<>();
        tools.add(Map.of("name", asking, "metadata", Map.of("needsApproval", true)));
        for (String each : tool) {
            tools.add(Map.of("name", each));
        }
        patch("/api/agents/" + agentId, Map.of("definition", Map.of("tools", tools)));
        return agentId;
    }

    private void patch(String path, Object body) {
        try {
            HttpResponse<String> response = HttpClient.newHttpClient().send(HttpRequest.newBuilder(
                            URI.create("http://127.0.0.1:" + port + path)).header("Content-Type", "application/json")
                    .method("PATCH", HttpRequest.BodyPublishers.ofString(new ObjectMapper().writeValueAsString(body))).build(),
                    HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() / 100 != 2) {
                throw new AssertionError("PATCH " + path + " answered " + response.statusCode() + ": "
                        + response.body());
            }
        } catch (IOException e) {
            throw new AssertionError("PUT " + path + " failed", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AssertionError(e);
        }
    }
}
