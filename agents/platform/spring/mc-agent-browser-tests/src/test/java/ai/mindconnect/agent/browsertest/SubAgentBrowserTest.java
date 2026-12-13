package ai.mindconnect.agent.browsertest;

import static ai.mindconnect.agent.browsertest.ApiClient.quoted;
import static ai.mindconnect.agent.browsertest.ApiClient.script;
import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;

import com.microsoft.playwright.Locator;
import com.microsoft.playwright.assertions.LocatorAssertions;

/** A background sub-agent of a lead whose turn has ended: what the lead's chat shows of it, live. */
class SubAgentBrowserTest extends ChatInBrowser {

    @Test
    void a_background_sub_agent_that_still_runs_shows_as_running_after_a_reload() {
        String sub = api.createAgent("bg-running");
        String session = api.openSession(lead(sub));
        open(session);
        send(script(runInBackground(sub, script("hold 10000", "answer Background report ready.")),
                "answer The lead is idle now."));
        assertThat(botMessage("The lead is idle now.")).isVisible();

        reload();

        Locator card = toolCard("↳ " + api.agentName(sub));
        assertThat(card).isVisible();
        // The sub-agent holds for 10 s: still running when the page is back.
        assertThat(card).containsText("running", new LocatorAssertions.ContainsTextOptions().setTimeout(2_000));
    }

    @Test
    void the_report_of_a_background_sub_agent_appears_in_the_idle_leads_chat_without_a_reload() {
        String sub = api.createAgent("bg-report");
        String session = api.openSession(lead(sub));
        open(session);
        send(script(runInBackground(sub, script("hold 1500", "answer Background report ready.")),
                "answer The lead is idle now."));
        assertThat(botMessage("The lead is idle now.")).isVisible();
        assertIdle();

        assertThat(page().locator(".chat-container").getByText("Background report ready.").first()).isVisible();
        assertIdle();
    }

    @Test
    @Disabled("known defect: the question of a background sub-agent does not reach the chat of the idle lead")
    void the_question_of_a_background_sub_agent_appears_while_the_lead_is_idle_without_a_reload() {
        String sub = api.createAgent("bg-asker", SmokeTools.CHANGE);
        String session = api.openSession(lead(sub));
        open(session);
        send(script(runInBackground(sub, script("hold 1500", "call smoke_change {\"text\":\"bg\"}",
                "answer Background changed {results}")), "answer The lead is idle now."));
        assertThat(botMessage("The lead is idle now.")).isVisible();

        try {
            assertThat(approvalCards()).hasCount(1);
            answerFirstCard("Allow once");

            assertThat(approvalCards()).hasCount(0);
            assertThat(page().locator(".chat-container").getByText("changed:bg").first()).isVisible();
        } finally {
            // An unanswered question would keep the sub-agent waiting, and the header's count busy, for later tests.
            api.interruptions(session).forEach(open -> api.answer(session, open.path("id").asText(),
                    Map.of("approved", false)));
        }
    }

    /** A lead that may call {@code sub}. */
    private String lead(String sub) {
        String lead = api.createAgent("lead");
        api.updateAgent(lead, Map.of("callableAgents", List.of(api.agentName(sub))));
        return lead;
    }

    private String runInBackground(String sub, String task) {
        return "call run_agent {\"name\":" + quoted(api.agentName(sub)) + ",\"message\":" + quoted(task)
                + ",\"background\":true}";
    }
}
