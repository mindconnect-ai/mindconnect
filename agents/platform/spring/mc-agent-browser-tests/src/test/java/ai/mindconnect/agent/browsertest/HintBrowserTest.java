package ai.mindconnect.agent.browsertest;

import static ai.mindconnect.agent.browsertest.ApiClient.script;
import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.microsoft.playwright.Locator;
import com.microsoft.playwright.options.BoundingBox;

/** What the chat tells the user about the turn and the session: the round cap, a changed agent. */
class HintBrowserTest extends ChatInBrowser {

    private static final String LONG_ANSWER = "This answer is long on purpose, so that a history of a dozen turns "
            + "fills more than one screen of the chat at every size of the window, the way a real conversation "
            + "does after a while: sentences, then more sentences, and still a few more after that.";

    @Test
    void an_answer_at_the_round_cap_is_shown_and_says_that_the_cap_was_reached() {
        String agent = api.createAgent("round-cap", SmokeTools.ECHO);
        api.updateAgent(agent, Map.of("maxIterations", 2));
        open(api.openSession(agent));

        send(script("loop smoke_echo {\"text\":\"again\"}"));

        assertThat(botMessage("Answered without tools.")).isVisible();
        assertThat(botMessage("round cap of 2 tool rounds")).isVisible();
        assertIdle();
    }

    @Test
    void the_changed_agent_hint_is_visible_and_clickable_at_every_window_size_and_starts_a_session_with_the_history()
            throws Exception {
        String agent = api.createAgent("changed");
        String session = api.openSession(agent);
        int turns = 12;
        for (int i = 1; i <= turns; i++) {
            try (SseStream turn = api.chat(session, script("answer Answer " + i + ": " + LONG_ANSWER))) {
                turn.awaitClosed();
            }
        }
        api.updateAgent(agent, Map.of("systemPrompt", "You are a changed smoke test agent."));

        for (int[] size : new int[][] {{1440, 900}, {768, 1024}, {375, 812}}) {
            page().setViewportSize(size[0], size[1]);
            open(session);
            assertClickable(button("Start a new session with this history"), size);
        }

        button("Start a new session with this history").click();

        assertThat(page().locator("#chat-agent-notice")).hasCount(0);
        assertThat(page().locator(".user-message")).hasCount(turns);
        assertThat(botMessage("Answer " + turns + ": ")).hasCount(1);
        assertThat(page()).not().hasURL(chatUrl(session));
        assertIdle();
    }

    /** Inside the window, and what a click at its centre hits is the button itself. */
    private void assertClickable(Locator button, int[] size) {
        assertThat(button).isVisible();
        BoundingBox box = button.boundingBox();
        String where = size[0] + "x" + size[1];
        assertThat(box.x).as("left edge at " + where).isGreaterThanOrEqualTo(0);
        assertThat(box.y).as("top edge at " + where).isGreaterThanOrEqualTo(0);
        assertThat(box.x + box.width).as("right edge at " + where).isLessThanOrEqualTo(size[0]);
        assertThat(box.y + box.height).as("bottom edge at " + where).isLessThanOrEqualTo(size[1]);
        // A trial click waits until the button is stable and would receive the click, and clicks nothing.
        button.click(new Locator.ClickOptions().setTrial(true));
        Object hit = page().evaluate("([x, y]) => { const el = document.elementFromPoint(x, y);"
                + " return el === null ? 'nothing' : el.closest('#chat-agent-notice-start') !== null ? 'the button'"
                + " : el.outerHTML.slice(0, 200); }", List.of(box.x + box.width / 2, box.y + box.height / 2));
        assertThat(hit).as("the element at the button's centre at " + where).isEqualTo("the button");
    }
}
