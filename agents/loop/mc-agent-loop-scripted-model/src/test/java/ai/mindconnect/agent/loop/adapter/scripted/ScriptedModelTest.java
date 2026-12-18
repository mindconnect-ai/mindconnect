package ai.mindconnect.agent.loop.adapter.scripted;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.LlmAnswer;
import ai.mindconnect.agent.loop.domain.LlmPrompt;
import ai.mindconnect.agent.loop.domain.ModelSettings;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.TurnFailedException;
import ai.mindconnect.agent.loop.domain.TurnFailure;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.TurnStreamEvent;
import ai.mindconnect.agent.loop.domain.Usage;
import ai.mindconnect.agent.loop.port.out.ModelRequest;

class ScriptedModelTest {

    @Test
    void each_call_takes_the_next_step_and_the_calls_are_kept() {
        ScriptedModel model = new ScriptedModel()
                .callTool("look_up_ticket", Map.of("key", "SUP-42"))
                .answer("SUP-42 is open.");

        LlmAnswer first = ask(model, "You help.", "How is SUP-42?");
        LlmAnswer second = ask(model, "You help.", "And now?");

        assertThat(first.messages().getFirst().toolCalls())
                .containsExactly(ToolCall.of("call-1", "look_up_ticket", Map.of("key", "SUP-42")));
        assertThat(second.messages()).extracting(TurnMessage::text).containsExactly("SUP-42 is open.");
        assertThat(model.requests()).extracting(ScriptedModel.Request::userTexts)
                .containsExactly(List.of("How is SUP-42?"), List.of("And now?"));
    }

    @Test
    void an_answer_reports_the_usage_last_set_and_names_the_model_the_settings_name() {
        ScriptedModel model = new ScriptedModel().answer("Default.").usage(120, 30).answer("Counted.");

        LlmAnswer first = ask(model, "You help.", "Hi");
        LlmAnswer second = model.ask(new ModelRequest(TurnId.of("t2"), SessionId.of("s1"), new LlmPrompt(ModelSettings.of("fast"), "You help.",
                List.of(), null, List.of(TurnMessage.user("Hi"))), event -> { }, () -> false));

        assertThat(first.usage()).isEqualTo(Usage.of(10, 1));
        assertThat(first.messages().getFirst().llmConfigName()).isEmpty();
        assertThat(second.usage()).isEqualTo(Usage.of(120, 30));
        assertThat(second.messages().getFirst().llmConfigName()).contains("fast");
        assertThat(second.messages().getFirst().modelName()).contains("fast");
    }

    @Test
    void a_failure_is_thrown_with_its_kind() {
        ScriptedModel model = new ScriptedModel().fail(TurnFailure.Kind.RATE_LIMITED, "rate limit (HTTP 429)");

        assertThatThrownBy(() -> ask(model, "You help.", "Hi"))
                .isInstanceOfSatisfying(TurnFailedException.class, failed -> assertThat(failed.failure())
                        .isEqualTo(new TurnFailure(TurnFailure.Kind.RATE_LIMITED, "rate limit (HTTP 429)")));
    }

    @Test
    void a_streamed_answer_is_heard_word_by_word_before_it_returns() {
        ScriptedModel model = new ScriptedModel().streamAnswer("Streamed words here.");
        List<TurnStreamEvent> heard = new ArrayList<>();

        LlmAnswer answer = model.ask(new ModelRequest(TurnId.of("t1"), SessionId.of("s1"), prompt("You help.", "Hi"), heard::add, () -> false));

        assertThat(heard).containsExactly(new TurnStreamEvent.TextDelta("Streamed "),
                new TurnStreamEvent.TextDelta("words "), new TurnStreamEvent.TextDelta("here."));
        assertThat(answer.messages()).extracting(TurnMessage::text).containsExactly("Streamed words here.");
    }

    @Test
    void a_sub_agent_takes_its_steps_from_its_own_script_whichever_asks_first() {
        ScriptedModel researcher = new ScriptedModel().answer("Found it.");
        ScriptedModel model = new ScriptedModel().answer("Done.").forAgent("You research", researcher);

        assertThat(ask(model, "You research tickets.", "Find SUP-42").messages().getFirst().text())
                .isEqualTo("Found it.");
        assertThat(ask(model, "You help.", "Hi").messages().getFirst().text()).isEqualTo("Done.");
        assertThat(researcher.requests()).hasSize(1);
        assertThat(model.requests()).extracting(ScriptedModel.Request::instructions).containsExactly("You help.");
    }

    @Test
    void a_held_step_is_given_once_the_test_releases_it() throws Exception {
        CompletableFuture<Void> release = new CompletableFuture<>();
        ScriptedModel model = new ScriptedModel().hold(release).answer("Released.");

        CompletableFuture<LlmAnswer> answer = CompletableFuture.supplyAsync(() -> ask(model, "You help.", "Hi"));

        model.nextRequest();
        assertThat(answer).isNotDone();
        release.complete(null);
        assertThat(answer.get(5, TimeUnit.SECONDS).messages().getFirst().text()).isEqualTo("Released.");
    }

    @Test
    void a_call_without_a_step_waits_for_the_test_to_answer_it() throws Exception {
        ScriptedModel model = new ScriptedModel();

        CompletableFuture<LlmAnswer> answer = CompletableFuture.supplyAsync(() -> ask(model, "You help.", "Hi"));

        assertThat(model.nextRequest().userTexts()).containsExactly("Hi");
        model.answer("Answered while asked.");
        assertThat(answer.get(5, TimeUnit.SECONDS).messages().getFirst().text()).isEqualTo("Answered while asked.");
        assertThat(model.isAskedWithin(Duration.ofMillis(50))).isFalse();
    }

    @Test
    void the_always_answer_takes_every_call_the_script_has_no_step_for() {
        ScriptedModel model = new ScriptedModel().answer("First.").alwaysAnswer("Again.");

        assertThat(ask(model, "You help.", "1").messages().getFirst().text()).isEqualTo("First.");
        assertThat(ask(model, "You help.", "2").messages().getFirst().text()).isEqualTo("Again.");
        assertThat(ask(model, "You help.", "3").messages().getFirst().text()).isEqualTo("Again.");
    }

    private static LlmAnswer ask(ScriptedModel model, String instructions, String said) {
        return model.ask(new ModelRequest(TurnId.of("t1"), SessionId.of("s1"), prompt(instructions, said), event -> { }, () -> false));
    }

    private static LlmPrompt prompt(String instructions, String said) {
        return new LlmPrompt(ModelSettings.NONE, instructions, List.of(), null, List.of(TurnMessage.user(said)));
    }
}
