package ai.mindconnect.agent.browsertest;

import static ai.mindconnect.agent.browsertest.ApiClient.script;
import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;

import org.junit.jupiter.api.Test;

/** Stop pressed in the chat: the chat ends clean and takes the next message. */
class StopBrowserTest extends ChatInBrowser {

    private static final String SLOW = "One two three four five six seven eight nine ten eleven twelve thirteen "
            + "fourteen fifteen sixteen seventeen eighteen nineteen twenty.";

    @Test
    void stop_while_a_tool_runs_leaves_a_clean_chat_that_takes_the_next_message() {
        String session = api.openSession(api.createAgent("stop-tool", SmokeTools.WAIT));
        open(session);
        send(script("call smoke_wait {\"millis\":\"8000\"}", "answer Never said."));
        assertThat(toolCard("smoke_wait — running")).isVisible();

        stopButton().click();

        assertCleanAfterStop();
        assertThat(toolCard("smoke_wait — running")).hasCount(0);
    }

    @Test
    void stop_while_the_answer_streams_leaves_a_clean_chat_that_takes_the_next_message() {
        String session = api.openSession(api.createAgent("stop-stream"));
        open(session);
        send(script("stream 20 250 " + SLOW));
        assertThat(botMessage("One")).isVisible();

        stopButton().click();

        assertCleanAfterStop();
        assertThat(botMessage("twenty.")).hasCount(0);
    }

    @Test
    void stop_right_after_allow_once_leaves_a_clean_chat_that_takes_the_next_message() {
        String session = api.openSession(agentAsking("stop-approved", SmokeTools.WAIT));
        open(session);
        send(script("call smoke_wait {\"millis\":\"8000\"}", "answer Never said."));
        assertThat(approvalCards()).hasCount(1);

        answerFirstCard("Allow once");
        stopButton().click();

        assertCleanAfterStop();
        assertThat(approvalCards()).hasCount(0);
        assertThat(toolCard("smoke_wait — running")).hasCount(0);
    }

    private void assertCleanAfterStop() {
        assertThat(page().getByText("The turn was cancelled.")).isVisible();
        assertIdle();
        send(script("answer After the stop."));
        assertThat(botMessage("After the stop.")).isVisible();
        assertIdle();
    }
}
