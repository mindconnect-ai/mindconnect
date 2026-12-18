package ai.mindconnect.agent.command;

import static ai.mindconnect.agent.command.ScriptedModel.call;
import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import ai.mindconnect.agent.command.CommandRunner.Outcome;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.management.builder.ManagementRuntimeBuilder;
import ai.mindconnect.agent.session.domain.TurnStatus;
import ai.mindconnect.agent.session.setting.InstallationSetting;
import ai.mindconnect.agent.session.taskqueue.service.TaskQueuePlugin;
import ai.mindconnect.agent.session.port.in.TurnService;

/**
 * A turn that needs an approval or an answer comes back with exit 10 and what it asks; the next
 * call — the next "process" — answers it with {@code mc resume}.
 */
@Timeout(60)
class ApprovalCommandTest {

    @TempDir
    Path home;
    @TempDir
    Path project;

    private final ScriptedModel model = new ScriptedModel();

    private CommandRunner mc() {
        return CommandRunner.scripted(home, project, model);
    }

    @Test
    void a_turn_that_needs_an_approval_waits_and_is_approved_in_the_next_call_and_the_tool_runs_once() {
        String session = mc().open();
        model.answer(call("c1", "file_write", Map.of("path", "notes.txt", "content", "hello")));

        Outcome asked = mc().run("--json", "ask", session, "Take a note.");

        assertThat(asked.exitCode()).isEqualTo(10);
        JsonNode result = asked.json();
        assertThat(result.get("status").asText()).isEqualTo("needs_approval");
        JsonNode interruption = result.get("interruptions").get(0);
        assertThat(interruption.get("id").asText()).isEqualTo("c1");
        assertThat(interruption.get("kind").asText()).isEqualTo("tool_approval");
        assertThat(interruption.get("sessionId").asText()).isEqualTo(session);
        assertThat(interruption.get("toolName").asText()).isEqualTo("file_write");
        assertThat(interruption.get("details").get("arguments").get("path").asText()).isEqualTo("notes.txt");
        assertThat(project.resolve("notes.txt")).doesNotExist();

        Outcome pending = mc().run("pending", session);
        assertThat(pending.exitCode()).isEqualTo(10);
        assertThat(pending.out()).contains("interruption c1: tool_approval file_write");

        model.answer(TurnMessage.assistant("Written."));
        Outcome resumed = mc().run("--json", "resume", session, "--approve", "c1");

        assertThat(resumed.exitCode()).isZero();
        assertThat(resumed.json().get("status").asText()).isEqualTo("done");
        assertThat(resumed.json().get("text").asText()).isEqualTo("Written.");
        assertThat(project.resolve("notes.txt")).hasContent("hello");
        assertThat(toolResults(session)).isEqualTo(1);
        assertThat(mc().run("--json", "pending", session).json().get("interruptions")).isEmpty();
    }

    @Test
    void a_rejected_approval_does_not_run_the_tool() {
        String session = mc().open();
        model.answer(call("c1", "file_write", Map.of("path", "notes.txt", "content", "hello")));
        mc().run("ask", session, "Take a note.");
        model.answer(TurnMessage.assistant("Not written."));

        Outcome resumed = mc().run("resume", session, "--reject", "c1", "Not here");

        assertThat(resumed.exitCode()).isZero();
        assertThat(resumed.out()).contains("Not written.", "status: done");
        assertThat(project.resolve("notes.txt")).doesNotExist();
        assertThat(model.prompts.getLast().history().getLast().text()).contains("Not here");
    }

    @Test
    void a_question_to_the_user_is_answered_in_the_next_call() {
        String session = mc().open();
        model.answer(call("c1", "ask_user", Map.of("question", "Which name?")));

        Outcome asked = mc().run("--json", "ask", session, "Name it.");

        assertThat(asked.exitCode()).isEqualTo(10);
        assertThat(asked.json().get("status").asText()).isEqualTo("needs_input");
        assertThat(asked.json().get("interruptions").get(0).get("details").get("question").asText()).isEqualTo("Which name?");
        model.answer(TurnMessage.assistant("Ada it is."));

        Outcome resumed = mc().run("resume", session, "--answer", "c1", "Ada");

        assertThat(resumed.exitCode()).isZero();
        assertThat(resumed.out()).contains("Ada it is.");
        assertThat(model.prompts.getLast().history().getLast().text()).contains("Ada");
    }

    @Test
    void always_holds_for_the_session_without_writing_the_homes_settings_file_and_the_next_write_does_not_ask() {
        String session = mc().open();
        model.answer(call("c1", "file_write", Map.of("path", "notes.txt", "content", "hello")));
        mc().run("ask", session, "Take a note.");
        model.answer(TurnMessage.assistant("Written."));

        assertThat(mc().run("resume", session, "--approve", "c1", "--always").exitCode()).isZero();

        assertThat(home.resolve("settings.json")).as("kept with the session").doesNotExist();
        model.answer(call("c2", "file_write", Map.of("path", "more.txt", "content", "again")),
                TurnMessage.assistant("Written again."));
        assertThat(mc().run("ask", session, "Another.").exitCode()).isZero();
        assertThat(project.resolve("more.txt")).hasContent("again");
    }

    @Test
    void an_approval_waits_seven_days_and_its_time_limit_task_is_due_then() throws IOException {
        String session = mc().open();
        model.answer(call("c1", "file_write", Map.of("path", "notes.txt", "content", "hello")));

        assertThat(mc().run("ask", session, "Take a note.").exitCode()).isEqualTo(10);

        assertThat(taskFiles()).filteredOn(name -> name.startsWith("approval-time-limit")).singleElement()
                .satisfies(name -> assertThat(Files.readString(home.resolve("data/task-queue/tasks").resolve(name)))
                        .contains("PT168H"));
    }

    @Test
    void the_environment_sets_another_approval_time_limit_and_a_negative_one_queues_no_time_limit_task() {
        String session = mc().open();
        model.answer(call("c1", "file_write", Map.of("path", "notes.txt", "content", "hello")));

        assertThat(mc().withEnvironment(Map.of("MC_APPROVAL_TIME_LIMIT", "-1s")).run("ask", session, "Take a note.")
                .exitCode()).isEqualTo(10);

        assertThat(taskFiles()).isNotEmpty().noneMatch(name -> name.startsWith("approval-time-limit"));
        assertThat(mc().withEnvironment(Map.of("MC_APPROVAL_TIME_LIMIT", "soon")).run("pending", session).exitCode())
                .isEqualTo(2);
    }

    @Test
    void an_answer_to_an_interruption_that_does_not_exist_is_not_found_and_changes_nothing() {
        String session = mc().open();
        model.answer(call("c1", "file_write", Map.of("path", "notes.txt", "content", "hello")));
        mc().run("ask", session, "Take a note.");

        Outcome resumed = mc().run("resume", session, "--approve", "no-such-call");

        assertThat(resumed.exitCode()).isEqualTo(4);
        assertThat(resumed.err()).contains("no-such-call");
        assertThat(mc().run("pending", session).out()).contains("interruption c1");
        assertThat(mc().run("resume", "no-such-session", "--approve", "c1").exitCode()).isEqualTo(4);
        assertThat(mc().run("resume", session).exitCode()).isEqualTo(2);
    }

    @Test
    void an_unknown_id_among_several_answers_is_said_with_exit_4_and_the_others_are_delivered() {
        String session = mc().open();
        model.answer(TurnMessage.toolCalls(List.of(
                ToolCall.of("c1", "file_write", Map.of("path", "one.txt", "content", "one")),
                ToolCall.of("c2", "file_write", Map.of("path", "two.txt", "content", "two")))));
        mc().run("ask", session, "Take two notes.");
        model.answer(TurnMessage.assistant("Both written."));

        Outcome resumed = mc().run("resume", session, "--approve", "c1", "--approve", "no-such-call",
                "--approve", "c2");

        assertThat(resumed.exitCode()).isEqualTo(4);
        assertThat(resumed.err()).contains("Not delivered", "no-such-call");
        assertThat(project.resolve("one.txt")).hasContent("one");
        assertThat(project.resolve("two.txt")).hasContent("two");
    }

    @Test
    void an_answer_of_the_wrong_kind_is_a_wrong_call_that_says_how_to_answer_and_leaves_its_question_open() {
        String session = mc().open();
        model.answer(TurnMessage.toolCalls(List.of(
                ToolCall.of("c1", "file_write", Map.of("path", "one.txt", "content", "one")),
                ToolCall.of("q1", "ask_user", Map.of("question", "Which name?")))));
        mc().run("ask", session, "Take a note.");

        Outcome decision = mc().run("resume", session, "--approve", "q1");
        Outcome words = mc().run("resume", session, "--answer", "c1", "Yes", "--answer", "q1", "Ada");

        assertThat(decision.exitCode()).isEqualTo(2);
        assertThat(decision.err()).contains("q1", "--answer");
        assertThat(words.exitCode()).isEqualTo(2);
        assertThat(words.err()).contains("c1", "--approve").doesNotContain("q1");
        assertThat(mc().run("--json", "pending", session).json().get("interruptions"))
                .extracting(each -> each.get("id").asText()).containsExactly("c1");
    }

    @Test
    void an_answer_another_came_before_is_said_with_exit_4_beside_what_the_turn_did() {
        String session = mc().open();
        model.answer(call("c1", "file_write", Map.of("path", "notes.txt", "content", "hello")));
        mc().run("ask", session, "Take a note.");
        model.answer(TurnMessage.assistant("Written."));

        Outcome resumed = mc().run("--json", "resume", session, "--approve", "c1", "--reject", "c1", "Too late");

        assertThat(resumed.exitCode()).isEqualTo(4);
        assertThat(resumed.err()).contains("Not delivered", "c1");
        assertThat(resumed.json().get("text").asText()).isEqualTo("Written.");
        assertThat(project.resolve("notes.txt")).hasContent("hello");
    }

    @Test
    void cancel_ends_the_waiting_turn_as_cancelled_before_its_process_ends() {
        String session = mc().open();
        model.answer(call("c1", "file_write", Map.of("path", "notes.txt", "content", "hello")));
        String turnId = mc().run("--json", "ask", session, "Take a note.").json().get("turnId").asText();

        assertThat(mc().run("cancel", session).exitCode()).isZero();

        try (ManagementRuntime runtime = new ManagementRuntimeBuilder().modelGateway(model)
                .dataDirectory(home.resolve("data")).setting(TaskQueuePlugin.RUN_WORKERS, false)
                .setting(InstallationSetting.TASK_QUEUE_PERSISTENCE, InstallationSetting.FILE).build()) {
            assertThat(runtime.get(TurnService.class).findTurn(TurnId.of(turnId)).orElseThrow().status()).isEqualTo(TurnStatus.CANCELLED);
        }
        assertThat(project.resolve("notes.txt")).doesNotExist();
    }

    @Test
    void an_ask_in_a_session_whose_turn_waits_is_refused_and_cancel_ends_that_turn() {
        String session = mc().open();
        model.answer(call("c1", "file_write", Map.of("path", "notes.txt", "content", "hello")));
        mc().run("ask", session, "Take a note.");

        Outcome refused = mc().run("ask", session, "Something else.");
        Outcome cancelled = mc().run("cancel", session);

        assertThat(refused.exitCode()).isEqualTo(2);
        assertThat(refused.err()).contains("mc resume", "mc cancel");
        assertThat(cancelled.exitCode()).isZero();
        assertThat(mc().run("--json", "pending", session).json().get("interruptions")).isEmpty();
        assertThat(mc().run("cancel", session).exitCode()).isEqualTo(4);
        model.answer(TurnMessage.assistant("Hello again."));
        assertThat(mc().run("ask", session, "Still there?").out()).contains("Hello again.");
    }

    @Test
    void a_turn_that_waits_reports_what_its_model_calls_cost_so_far_and_the_resume_adds_its_own() {
        String session = mc().open();
        model.answer(call("c1", "file_write", Map.of("path", "notes.txt", "content", "hello")));

        Outcome asked = mc().run("--json", "ask", session, "Take a note.");
        Outcome askedInText = mc().run("pending", session);

        assertThat(asked.json().get("usage").get("inputTokens").asLong()).isEqualTo(10);
        assertThat(asked.json().get("usage").get("outputTokens").asLong()).isEqualTo(1);
        assertThat(asked.json().get("turns").get(0).get("status").asText()).isEqualTo("needs_approval");
        assertThat(askedInText.exitCode()).isEqualTo(10);
        model.answer(TurnMessage.assistant("Written."));
        Outcome resumed = mc().run("resume", session, "--approve", "c1");
        assertThat(resumed.out()).contains("usage: 20 input, 2 output tokens");
    }

    @Test
    void several_answers_to_one_turn_are_given_in_one_resume() {
        String session = mc().open();
        model.answer(TurnMessage.toolCalls(List.of(
                ToolCall.of("c1", "file_write", Map.of("path", "one.txt", "content", "one")),
                ToolCall.of("c2", "file_write", Map.of("path", "two.txt", "content", "two")))));
        Outcome asked = mc().run("--json", "ask", session, "Take two notes.");
        assertThat(asked.json().get("interruptions")).extracting(each -> each.get("id").asText())
                .containsExactlyInAnyOrder("c1", "c2");
        model.answer(TurnMessage.assistant("One written."));

        Outcome resumed = mc().run("--json", "resume", session, "--approve", "c1", "--reject", "c2", "Not that one");

        assertThat(resumed.exitCode()).isZero();
        assertThat(resumed.json().get("text").asText()).isEqualTo("One written.");
        assertThat(project.resolve("one.txt")).hasContent("one");
        assertThat(project.resolve("two.txt")).doesNotExist();
    }

    @Test
    void the_messages_of_a_session_name_the_tool_and_its_arguments_of_each_call() {
        String session = mc().open();
        model.answer(call("c1", "file_write", Map.of("path", "notes.txt", "content", "hello")));
        mc().run("ask", session, "Take a note.");
        model.answer(TurnMessage.assistant("Written."));
        mc().run("resume", session, "--approve", "c1");

        Outcome shown = mc().run("session", "show", session, "--messages");
        JsonNode messages = mc().run("--json", "session", "show", session, "--messages").json().get("messages");

        assertThat(shown.out()).containsPattern("#\\d+ tool_call: c1 file_write \\{.*path=notes.txt.*}")
                .containsPattern("#\\d+ tool_dispatched: c1 file_write")
                .containsPattern("#\\d+ interruption: c1 file_write")
                .containsPattern("#\\d+ tool_result: c1 file_write \\S");
        JsonNode called = messages.get(1).get("calls").get(0);
        assertThat(messages.get(1).get("type").asText()).isEqualTo("tool_call");
        assertThat(called.get("tool").asText()).isEqualTo("file_write");
        assertThat(called.get("arguments").get("content").asText()).isEqualTo("hello");
        // The marker of the call and what it asked, each naming the call; which is stored first is not fixed.
        assertThat(List.of(messages.get(2).get("type").asText(), messages.get(3).get("type").asText()))
                .containsExactlyInAnyOrder("tool_dispatched", "interruption");
        assertThat(messages.get(2).get("calls").get(0).get("callId").asText()).isEqualTo("c1");
        assertThat(messages.get(3).get("calls").get(0).get("callId").asText()).isEqualTo("c1");
    }

    @Test
    void the_built_in_assistant_offers_bash_and_asks_before_it_runs() {
        String session = mc().open();
        model.answer(call("c1", "bash", Map.of("command", "echo hi > out.txt")));

        Outcome asked = mc().run("--json", "ask", session, "Run it.");

        assertThat(model.prompts.getLast().tools()).extracting(ToolDefinition::name)
                .contains("bash", "file_edit", "glob", "file_read", "file_write", "file_list", "grep");
        assertThat(asked.exitCode()).isEqualTo(10);
        assertThat(asked.json().get("interruptions").get(0).get("toolName").asText()).isEqualTo("bash");
        assertThat(project.resolve("out.txt")).doesNotExist();
        model.answer(TurnMessage.assistant("Ran it."));
        assertThat(mc().run("resume", session, "--approve", "c1").exitCode()).isZero();
        assertThat(project.resolve("out.txt")).exists();
    }

    private int toolResults(String session) {
        JsonNode messages = mc().run("--json", "session", "show", session, "--messages").json().get("messages");
        int count = 0;
        for (JsonNode message : messages) {
            count += "tool_result".equals(message.get("type").asText()) ? 1 : 0;
        }
        return count;
    }

    private List<String> taskFiles() {
        try (Stream<Path> files = Files.list(home.resolve("data/task-queue/tasks"))) {
            return files.map(file -> file.getFileName().toString()).filter(name -> name.endsWith(".json")).toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
