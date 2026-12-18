package ai.mindconnect.agent.browsertest;

import static ai.mindconnect.agent.browsertest.ApiClient.script;
import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;

import com.microsoft.playwright.assertions.LocatorAssertions;

/** Approval cards as the chat draws them: live, answered, and what the chat shows after the answer. */
class ApprovalBrowserTest extends ChatInBrowser {

    /**
     * Watches the chat from the moment the approval is answered until the tool's result is drawn: once the
     * running card and the typing bubble are there, the chat must not lose them, or the user's message,
     * for longer than one redraw. Each gap longer than that is reported in milliseconds.
     */
    private static final String WATCH_FOR_GAPS = """
            () => {
              const summaries = () => [...document.querySelectorAll('summary.sui-activity-summary')]
                  .map(s => s.textContent);
              const drawn = () => {
                if (summaries().some(s => s.includes('✓ smoke_wait'))) return true;
                return summaries().some(s => s.includes('smoke_wait — running'))
                    && document.querySelector('.chat-typing-row') !== null
                    && document.querySelector('.user-message') !== null;
              };
              let seen = false, since = null;
              window.chatGaps = [];
              const check = () => {
                const now = performance.now();
                if (drawn()) {
                  if (since !== null && now - since > 250) window.chatGaps.push(Math.round(now - since));
                  seen = true; since = null;
                } else if (seen && since === null) {
                  since = now;
                }
              };
              new MutationObserver(check).observe(document.documentElement,
                  {childList: true, subtree: true, characterData: true});
              window.chatGapsSoFar = () => {
                check();
                return since === null ? window.chatGaps
                    : window.chatGaps.concat([Math.round(performance.now() - since)]);
              };
            }
            """;

    @Test
    void after_allow_once_the_chat_shows_the_running_tool_and_the_typing_bubble_until_the_result_arrives() {
        String session = api.openSession(agentAsking("allow-once", SmokeTools.WAIT));
        open(session);
        // The count is the whole queue's: what an earlier test left running has to end first.
        assertThat(taskCount()).hasText("idle", new LocatorAssertions.HasTextOptions().setTimeout(30_000));
        send(script("call smoke_wait {\"millis\":\"4000\"}", "answer Waited {results}"));

        assertThat(approvalCards()).hasCount(1);
        assertThat(taskCount()).hasText("0 running · 1 waiting");
        page().evaluate(WATCH_FOR_GAPS);
        answerFirstCard("Allow once");

        assertThat(approvalCards()).hasCount(0);
        assertThat(toolCard("smoke_wait — running")).isVisible();
        assertThat(typing()).isVisible();
        assertThat(taskCount()).hasText(Pattern.compile("^1 running"));

        assertThat(botMessage("Waited waited:4000")).isVisible();
        assertThat(toolCard("✓ smoke_wait")).isVisible();
        @SuppressWarnings("unchecked")
        List<Object> gaps = (List<Object>) page().evaluate("() => window.chatGapsSoFar()");
        assertThat(gaps).as("times in ms the running card, the typing bubble or the message was gone").isEmpty();
        assertIdle();
        assertThat(taskCount()).hasText("idle");
    }

    @Test
    void allow_for_this_session_answers_the_parallel_card_of_the_same_tool_too() {
        String session = api.openSession(api.createAgent("allow-session", SmokeTools.CHANGE));
        open(session);
        send(script("call smoke_change {\"text\":\"a\"}", "+call smoke_change {\"text\":\"b\"}",
                "answer Changed {results}"));

        assertThat(approvalCards()).hasCount(2);
        answerFirstCard("Allow for this session");

        assertThat(approvalCards()).hasCount(0);
        // The parallel results come in either order.
        assertThat(botMessage("Changed ")).containsText("changed:a");
        assertThat(botMessage("Changed ")).containsText("changed:b");
        assertThat(toolCard("✓ smoke_change")).hasCount(2);
        assertIdle();
    }

    @Test
    void a_rejected_call_shows_as_not_approved_and_the_same_call_again_brings_no_second_card() {
        String session = api.openSession(api.createAgent("reject", SmokeTools.CHANGE));
        open(session);
        send(script("call smoke_change {\"text\":\"no\"}", "call smoke_change {\"text\":\"no\"}",
                "answer After the refusal."));

        assertThat(approvalCards()).hasCount(1);
        answerFirstCard("Reject");

        assertThat(botMessage("After the refusal.")).isVisible();
        assertThat(toolCard("smoke_change  (not approved)").first()).isVisible();
        assertThat(toolCard("✓ smoke_change")).hasCount(0);
        assertThat(approvalCards()).hasCount(0);
        assertIdle();
    }
}
