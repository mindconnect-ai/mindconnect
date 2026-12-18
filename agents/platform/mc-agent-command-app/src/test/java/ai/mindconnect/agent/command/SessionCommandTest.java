package ai.mindconnect.agent.command;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import ai.mindconnect.agent.command.CommandRunner.Outcome;
import ai.mindconnect.agent.loop.domain.TurnFailedException;
import ai.mindconnect.agent.loop.domain.TurnFailure;
import ai.mindconnect.agent.loop.domain.TurnMessage;

/** Sessions opened, asked in, listed, forked, renamed, shown and deleted — one call per "process". */
@Timeout(60)
class SessionCommandTest {

    @TempDir
    Path home;
    @TempDir
    Path project;

    private final ScriptedModel model = new ScriptedModel();

    private CommandRunner mc() {
        return CommandRunner.scripted(home, project, model);
    }

    @Test
    void a_session_is_opened_asked_in_and_listed_in_text() {
        String session = mc().open();
        model.answer(TurnMessage.assistant("Hello there."));

        Outcome asked = mc().run("ask", session, "Hi.");

        assertThat(asked.exitCode()).isZero();
        assertThat(asked.out()).contains("Hello there.", "status: done", "session: " + session);
        Outcome listed = mc().run("session", "list");
        assertThat(listed.exitCode()).isZero();
        assertThat(listed.out()).contains(session, "assistant");
    }

    @Test
    void an_answer_the_model_streams_is_printed_while_it_comes_and_once() {
        String session = mc().open();
        model.answer(new ScriptedModel.Streamed("Streamed words here."));

        Outcome asked = mc().run("ask", session, "Hi.");

        assertThat(asked.exitCode()).isZero();
        assertThat(asked.out()).startsWith("Streamed words here.");
        assertThat(asked.out().split("Streamed words here.", -1)).hasSize(2);
    }

    @Test
    void with_json_an_ask_prints_one_object_at_the_end() {
        String session = mc().open();
        model.answer(new ScriptedModel.Streamed("Hello there."));

        Outcome asked = mc().run("--json", "ask", session, "Hi.");

        assertThat(asked.exitCode()).isZero();
        JsonNode result = asked.json();
        assertThat(result.get("sessionId").asText()).isEqualTo(session);
        assertThat(result.get("turnId").asText()).isNotBlank();
        assertThat(result.get("status").asText()).isEqualTo("done");
        assertThat(result.get("text").asText()).isEqualTo("Hello there.");
        assertThat(result.get("interruptions")).isEmpty();
        assertThat(result.get("usage").get("inputTokens").asLong()).isEqualTo(10);
        assertThat(result.get("error").isNull()).isTrue();
        assertThat(result.get("errorKind").isNull()).isTrue();
        assertThat(mc().run("--json", "session", "list").json().get("sessions"))
                .extracting(each -> each.get("id").asText()).containsExactly(session);
    }

    @Test
    void a_turn_whose_model_fails_ends_with_exit_one_and_the_error() {
        String session = mc().open();
        model.answer(new IllegalStateException("The provider is down"));

        Outcome asked = mc().run("--json", "ask", session, "Hi.");

        assertThat(asked.exitCode()).isEqualTo(1);
        assertThat(asked.json().get("status").asText()).isEqualTo("failed");
        assertThat(asked.json().get("error").asText()).contains("The provider is down");
        assertThat(asked.json().get("errorKind").asText()).isEqualTo("other");
    }

    @Test
    void a_turn_refused_for_the_rate_limit_says_its_kind_in_json_and_in_text() {
        String session = mc().open();
        model.answer(rateLimited(), rateLimited());

        Outcome asked = mc().run("--json", "ask", session, "Hi.");
        Outcome askedInText = mc().run("ask", session, "Hi again.");

        assertThat(asked.exitCode()).isEqualTo(1);
        JsonNode result = asked.json();
        assertThat(result.get("error").asText()).contains("rate limit");
        assertThat(result.get("errorKind").asText()).isEqualTo("rate_limited");
        assertThat(result.get("turns").get(0).get("errorKind").asText()).isEqualTo("rate_limited");
        assertThat(askedInText.exitCode()).isEqualTo(1);
        assertThat(askedInText.out()).contains("status: failed", "error kind: rate_limited");
    }

    private static TurnFailedException rateLimited() {
        return new TurnFailedException(new TurnFailure(TurnFailure.Kind.RATE_LIMITED, "rate limit (HTTP 429)"), null);
    }

    @Test
    void a_session_is_forked_forked_as_child_renamed_shown_with_its_messages_and_deleted() {
        String session = mc().open();
        model.answer(TurnMessage.assistant("Hello there."));
        mc().run("ask", session, "Hi.");

        String fork = mc().run("session", "fork", session).out().strip();
        Outcome child = mc().run("--json", "session", "fork", session, "--child");
        Outcome renamed = mc().run("session", "rename", fork, "Second try");
        Outcome shown = mc().run("session", "show", fork, "--messages");

        assertThat(fork).isNotEqualTo(session);
        assertThat(child.json().get("parentId").asText()).isEqualTo(session);
        assertThat(renamed.out()).contains("Second try");
        assertThat(shown.out()).contains("title: Second try", "user: Hi.", "assistant: Hello there.");
        assertThat(mc().run("session", "list").out()).contains(session, fork)
                .doesNotContain(child.json().get("id").asText());

        assertThat(mc().run("session", "delete", fork).exitCode()).isZero();
        assertThat(mc().run("session", "show", fork).exitCode()).isEqualTo(4);
        assertThat(mc().run("session", "list").out()).doesNotContain(fork);
    }

    @Test
    void a_fork_taken_as_child_is_listed_under_its_source_and_shown_with_it() {
        String session = mc().open();
        String child = mc().run("session", "fork", session, "--child").out().strip();

        Outcome children = mc().run("--json", "session", "list", "--children", session);
        Outcome shown = mc().run("session", "show", session);

        assertThat(children.exitCode()).isZero();
        assertThat(children.json().get("sessions")).extracting(each -> each.get("id").asText()).containsExactly(child);
        assertThat(mc().run("session", "list", "--children", session).out()).contains(child, "assistant");
        assertThat(shown.out()).contains("children:", "  " + child + "  idle  assistant");
        assertThat(mc().run("--json", "session", "show", child).json().get("children")).isEmpty();
        assertThat(mc().run("session", "list", "--children", "no-such-session").exitCode()).isEqualTo(4);
    }

    @Test
    void a_session_that_does_not_exist_is_not_found() {
        assertThat(mc().run("ask", "no-such-session", "Hi.").exitCode()).isEqualTo(4);
        assertThat(mc().run("session", "show", "no-such-session").exitCode()).isEqualTo(4);
        assertThat(mc().run("session", "delete", "no-such-session").exitCode()).isEqualTo(4);
    }

    @Test
    void a_wrong_call_ends_with_exit_two_and_the_usage_text() {
        Outcome unknown = mc().run("sesion", "list");
        Outcome missing = mc().run("ask");
        Outcome extra = mc().run("session", "list", "now");

        assertThat(unknown.exitCode()).isEqualTo(2);
        assertThat(unknown.err()).contains("Unknown command", "Usage: mc", "Exit codes:");
        assertThat(missing.exitCode()).isEqualTo(2);
        assertThat(missing.err()).contains("Missing session id", "Usage: mc");
        assertThat(extra.exitCode()).isEqualTo(2);
        assertThat(mc().run().exitCode()).isEqualTo(2);
    }

    @Test
    void help_prints_the_usage_text_with_the_exit_codes() {
        Outcome help = mc().run("help");

        assertThat(help.exitCode()).isZero();
        assertThat(help.out()).contains("mc session open", "mc resume", "10  the turn waits");
    }
}
