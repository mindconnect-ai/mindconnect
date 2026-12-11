package ai.mindconnect.agent.browsertest;

import static ai.mindconnect.agent.browsertest.ApiClient.script;
import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.JsonNode;

/** A page loaded while a turn runs, and a page of a stored history the turn left unfinished. */
class ReloadBrowserTest extends ChatInBrowser {

    private static final String SLOW = "Alpha beta gamma delta epsilon zeta eta theta iota kappa.";

    @Test
    void a_reload_in_the_middle_of_a_turn_shows_the_running_turn_and_draws_it_to_its_end() {
        String session = api.openSession(api.createAgent("reload", SmokeTools.WAIT));
        open(session);
        send(script("call smoke_wait {\"millis\":\"3000\"}", "stream 10 400 " + SLOW));
        assertThat(toolCard("smoke_wait — running")).isVisible();

        reload();

        assertThat(toolCard("smoke_wait — running")).isVisible();
        assertThat(stopButton()).isVisible();
        assertThat(botMessage("Alpha")).isVisible();

        reload();

        assertThat(stopButton()).isVisible();
        assertThat(botMessage(SLOW)).hasCount(1);
        assertThat(toolCard("✓ smoke_wait")).hasCount(1);
        assertThat(page().locator(".user-message")).hasCount(1);
        assertIdle();
    }

    @Test
    void a_stored_call_without_a_result_does_not_keep_the_page_from_drawing_or_the_next_turn_from_answering()
            throws Exception {
        String session = sessionWithAnOpenCall();

        open(session);

        assertThat(page().locator(".user-message")).hasCount(1);
        assertIdle();
        send(script("answer The model read: {roles}"));
        assertThat(botMessage("The model read: user,assistant,tool,user")).isVisible();
        assertIdle();
    }

    @Test
    @Disabled("known defect: a stored tool call without a result is not drawn at all when no turn runs")
    void a_stored_call_without_a_result_is_drawn_as_a_call_that_no_longer_runs() throws Exception {
        String session = sessionWithAnOpenCall();

        open(session);

        assertThat(toolCard("smoke_echo")).hasCount(1);
        assertThat(toolCard("smoke_echo — running")).hasCount(0);
    }

    /** What a crash between a call and its result leaves behind: the call stored, its result not. */
    private String sessionWithAnOpenCall() throws Exception {
        String session = api.openSession(api.createAgent("open-call", SmokeTools.ECHO));
        try (SseStream turn = api.chat(session, script("call smoke_echo {\"text\":\"lost\"}", "answer Done."))) {
            turn.awaitClosed();
        }
        List<JsonNode> history = api.history(session);
        long resultSeq = history.stream()
                .filter(entry -> entry.path("message").path("type").asText().equals("TOOL_RESULT"))
                .findFirst().orElseThrow().path("sequence").asLong();
        assertThat(api.deleteMessages(session, resultSeq, history.getLast().path("sequence").asLong()))
                .isEqualTo(200);
        return session;
    }
}
