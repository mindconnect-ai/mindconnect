package ai.mindconnect.agent.command;

import static ai.mindconnect.agent.command.ScriptedModel.call;
import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import ai.mindconnect.agent.command.CommandRunner.Outcome;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.session.domain.SessionHook;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * A sub-agent the built-in assistant runs in the background, from the home's {@code agents/}: the
 * call that started it lasts until the session tree rests, so the sub-agent runs in that process,
 * and what the lead makes of its report is printed with the lead's first answer.
 *
 * <p>Where a report lands is the runtime's choice between two legitimate orders: one that comes
 * while the lead's turn still runs is taken up in that turn, one that comes after it opens a turn of
 * its own. A test that asserts the second holds the operator's answer until a turn of the lead's
 * session has ended ({@link #releasedAfterALeadTurn}), so the order is set and nothing waits on time.
 */
@Timeout(60)
class BackgroundSubAgentCommandTest {

    private static final String OPERATES = "You operate.";

    @TempDir
    Path home;
    @TempDir
    Path project;

    private final ScriptedModel model = new ScriptedModel();

    @BeforeEach
    void an_operator_in_the_home() throws IOException {
        Files.createDirectories(home.resolve("agents"));
        Files.writeString(home.resolve("agents/operator.md"), """
                ---
                description: Runs commands.
                tools: bash
                ---
                You operate.""");
    }

    private CommandRunner mc() {
        return CommandRunner.scripted(home, project, model);
    }

    /**
     * {@code mc} with a plugin that completes {@code release} once a turn of {@code session} has ended:
     * the hook runs after the turn has stopped taking up messages, so a report that comes later opens a
     * turn of its own.
     */
    private CommandRunner releasedAfterALeadTurn(String session, CompletableFuture<Void> release) {
        return new CommandRunner(home, project, (builder, any, turn) -> {
            builder.modelGateway(model).plugin(new TurnEndOf(session, release));
            return "scripted";
        });
    }

    private record TurnEndOf(String sessionId, CompletableFuture<Void> ended) implements Plugin {

        @Override
        public String name() {
            return "turn-end-of-" + sessionId;
        }

        @Override
        public void install(PluginRegistry registry) {
            registry.listen(SessionHook.TURN_END, (context, turn) -> {
                if (turn.sessionId().value().equals(sessionId)) {
                    ended.complete(null);
                }
            });
        }
    }

    @Test
    void a_background_sub_agent_runs_to_its_end_within_the_ask_and_the_leads_report_turn_is_printed() {
        String session = mc().open();
        CompletableFuture<Void> leadTurnEnded = new CompletableFuture<>();
        model.answer(runOperatorInTheBackground(), TurnMessage.assistant("Started."),
                TurnMessage.assistant("The operator ran it."));
        model.answerAs(OPERATES, ScriptedModel.Held.until(leadTurnEnded, TurnMessage.assistant("Ran it.")));

        Outcome asked = releasedAfterALeadTurn(session, leadTurnEnded).run("--json", "ask", session, "Have it run.");

        assertThat(asked.exitCode()).isZero();
        JsonNode result = asked.json();
        assertThat(result.get("status").asText()).isEqualTo("done");
        assertThat(result.get("text").asText()).isEqualTo("The operator ran it.");
        assertThat(result.get("turns")).extracting(turn -> turn.get("text").asText())
                .containsExactly("Started.", "The operator ran it.");
        assertThat(result.get("turnId").asText()).isEqualTo(result.get("turns").get(0).get("turnId").asText());
        assertThat(result.get("usage").get("inputTokens").asLong()).isEqualTo(30);
        assertThat(model.prompts).anyMatch(prompt -> prompt.instructions().startsWith(OPERATES));
    }

    @Test
    void in_text_mode_the_answers_of_both_turns_are_streamed_in_order_on_lines_of_their_own() {
        String session = mc().open();
        CompletableFuture<Void> leadTurnEnded = new CompletableFuture<>();
        model.answer(runOperatorInTheBackground(), new ScriptedModel.Streamed("Started."),
                new ScriptedModel.Streamed("The operator ran it."));
        model.answerAs(OPERATES, ScriptedModel.Held.until(leadTurnEnded, TurnMessage.assistant("Ran it.")));

        Outcome asked = releasedAfterALeadTurn(session, leadTurnEnded).run("ask", session, "Have it run.");

        assertThat(asked.exitCode()).isZero();
        assertThat(asked.out()).startsWith("Started." + System.lineSeparator() + "The operator ran it."
                + System.lineSeparator() + "status: done");
        assertThat(asked.out().split("The operator ran it.", -1)).hasSize(2);
    }

    @Test
    void the_sub_agents_session_is_a_child_of_the_session_in_list_and_show() {
        String session = mc().open();
        model.answer(runOperatorInTheBackground(), TurnMessage.assistant("Started."),
                TurnMessage.assistant("The operator ran it."));
        model.answerAs(OPERATES, TurnMessage.assistant("Ran it."));
        mc().run("ask", session, "Have it run.");

        Outcome children = mc().run("--json", "session", "list", "--children", session);
        Outcome shown = mc().run("--json", "session", "show", session);

        assertThat(children.exitCode()).isZero();
        JsonNode child = children.json().get("sessions").get(0);
        assertThat(child.get("agent").asText()).isEqualTo("operator");
        assertThat(child.get("parentId").asText()).isEqualTo(session);
        assertThat(shown.json().get("children")).extracting(each -> each.get("id").asText())
                .containsExactly(child.get("id").asText());
        assertThat(mc().run("session", "show", session).out()).contains("children:", child.get("id").asText() + "  ");
        assertThat(mc().run("session", "list").out()).doesNotContain(child.get("id").asText());
    }

    @Test
    void a_background_sub_agent_that_needs_an_approval_ends_the_ask_with_exit_10_and_resume_lets_it_finish() {
        String session = mc().open();
        model.answer(runOperatorInTheBackground(), TurnMessage.assistant("Started."),
                TurnMessage.assistant("The operator ran it."));
        model.answerAs(OPERATES, call("b1", "bash", Map.of("command", "echo ran > ran.txt")),
                TurnMessage.assistant("Ran it."));

        Outcome asked = mc().run("--json", "ask", session, "Have it run.");

        assertThat(asked.exitCode()).isEqualTo(10);
        JsonNode result = asked.json();
        assertThat(result.get("status").asText()).isEqualTo("needs_approval");
        assertThat(result.get("text").asText()).isEqualTo("Started.");
        JsonNode interruption = result.get("interruptions").get(0);
        assertThat(interruption.get("id").asText()).isEqualTo("b1");
        assertThat(interruption.get("toolName").asText()).isEqualTo("bash");
        assertThat(interruption.get("sessionId").asText()).isNotEqualTo(session);
        assertThat(project.resolve("ran.txt")).doesNotExist();
        assertThat(mc().run("pending", session).exitCode()).isEqualTo(10);

        Outcome resumed = mc().run("--json", "resume", session, "--approve", "b1");

        assertThat(resumed.exitCode()).isZero();
        assertThat(resumed.json().get("status").asText()).isEqualTo("done");
        assertThat(resumed.json().get("text").asText()).isEqualTo("The operator ran it.");
        assertThat(resumed.json().get("interruptions")).isEmpty();
        assertThat(project.resolve("ran.txt")).exists();
        assertThat(mc().run("pending", session).exitCode()).isZero();
    }

    @Test
    void when_the_background_wait_has_passed_the_ask_is_busy_and_the_next_ask_finishes_the_work() {
        String session = mc().open();
        CompletableFuture<Void> operatorMayAnswer = new CompletableFuture<>();
        model.answer(runOperatorInTheBackground(), TurnMessage.assistant("Started."));
        model.answerAs(OPERATES, ScriptedModel.Held.until(operatorMayAnswer, TurnMessage.assistant("Ran it.")));

        Outcome asked = mc().run("--json", "--background-wait", "1", "ask", session, "Have it run.");

        assertThat(asked.exitCode()).isEqualTo(11);
        assertThat(asked.json().get("status").asText()).isEqualTo("busy");
        assertThat(asked.json().get("text").asText()).isEqualTo("Started.");

        // A command that runs no turn leaves the handed-back turn queued: no model call is made.
        int calls = model.prompts.size();
        assertThat(mc().run("pending", session).exitCode()).isZero();
        assertThat(mc().run("session", "show", session).exitCode()).isZero();
        assertThat(mc().run("session", "list").exitCode()).isZero();
        assertThat(model.prompts).hasSize(calls);

        // The operator's turn was handed back as the process ended; the next call runs it, held until
        // the turn asked for has ended, so its report opens a turn of its own: the lead reads it in this call.
        model.answer(TurnMessage.assistant("First."), TurnMessage.assistant("Second."));
        Outcome next = releasedAfterALeadTurn(session, operatorMayAnswer).run("--json", "ask", session, "Is it done?");

        assertThat(next.exitCode()).isZero();
        assertThat(next.json().get("status").asText()).isEqualTo("done");
        assertThat(next.json().get("turns")).extracting(turn -> turn.get("text").asText())
                .containsExactly("First.", "Second.");
        assertThat(next.json().get("text").asText()).isEqualTo("Second.");
        assertThat(model.prompts).anyMatch(prompt -> !prompt.instructions().startsWith(OPERATES)
                && prompt.history().stream().anyMatch(message -> message.text().endsWith("Ran it.")));
        assertThat(mc().run("--background-wait", "soon", "ask", session, "Hi.").exitCode()).isEqualTo(2);
    }

    private static TurnMessage runOperatorInTheBackground() {
        return call("c1", "run_agent", Map.of("name", "operator", "message", "Run it.", "background", true));
    }
}
