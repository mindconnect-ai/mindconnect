package ai.mindconnect.agent.loop.builder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.adapter.memory.InMemoryTurnJournal;
import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.LlmAnswer;
import ai.mindconnect.agent.loop.domain.LlmPrompt;
import ai.mindconnect.agent.loop.domain.PermissionRule;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.ToolOutput;
import ai.mindconnect.agent.loop.domain.TurnHistory;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.TurnMessage.Type;
import ai.mindconnect.agent.loop.domain.TurnOutcome;
import ai.mindconnect.agent.loop.domain.TurnStreamEvent;
import ai.mindconnect.agent.loop.domain.Usage;
import ai.mindconnect.agent.loop.port.in.AgentLoop;
import ai.mindconnect.agent.loop.port.in.TurnContext;
import ai.mindconnect.agent.loop.port.out.ModelGateway;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.loop.port.out.TurnEventListener;

/**
 * What a call of a bare loop asks is a message of the journal, and the answer is written onto it:
 * the journal is all a turn that waits is resumed from, by the same loop or by one made anew.
 */
class AgentLoopInterruptionTest {

    private static final SessionId SESSION = SessionId.of("local");

    /** Answers from a script, one entry per model call, and keeps what each call was asked with. */
    private static final class ScriptedModel implements ModelGateway {
        private final Deque<TurnMessage> script = new ArrayDeque<>();
        private final List<List<TurnMessage>> askedWith = new ArrayList<>();

        ScriptedModel answer(TurnMessage message) {
            script.add(message);
            return this;
        }

        @Override
        public LlmAnswer ask(TurnId requestId, SessionId sessionId, LlmPrompt prompt, TurnEventListener events,
                             BooleanSupplier cancelRequested) {
            askedWith.add(TurnHistory.asModelReadsIt(prompt.history()));
            return LlmAnswer.of(List.of(script.pop()), Usage.of(1, 1));
        }

        @Override
        public void cancel(TurnId requestId) {
        }
    }

    private final AtomicInteger deletions = new AtomicInteger();
    private final Tool delete = Tool.of(new ToolDefinition("delete_file", "Deletes.", Map.of("type", "object")),
            arguments -> {
                deletions.incrementAndGet();
                return "deleted " + arguments.get("path");
            });
    /** Asks the user where to deploy, once it may run at all. */
    private final Tool deploy = new Tool() {
        @Override
        public ToolDefinition definition() {
            return new ToolDefinition("deploy", "Deploys.", Map.of("type", "object"));
        }

        @Override
        public ToolOutput execute(ToolCall call) {
            return ToolOutput.interrupt(Interruption.USER_INPUT, Map.of(Interruption.QUESTION, "Which stage?"));
        }
    };
    private final ScriptedModel model = new ScriptedModel();
    private final InMemoryTurnJournal journal = new InMemoryTurnJournal();
    private final List<TurnStreamEvent> events = new ArrayList<>();
    private final TurnContext turn = new TurnContext(TurnId.of("t1"), SESSION, journal, events::add, List::of, List.of());

    private AgentLoop loop() {
        return new AgentLoopBuilder().modelGateway(model).instructions("Tidy up.").tool(delete, deploy)
                .permissionRule(PermissionRule.ask("delete_file"), PermissionRule.ask("deploy")).build();
    }

    private static TurnMessage calls(ToolCall... calls) {
        return TurnMessage.toolCalls(List.of(calls));
    }

    private static ToolCall deleteCall(String callId) {
        return ToolCall.of(callId, "delete_file", Map.of("path", "a.tmp"));
    }

    private List<Type> types() {
        return journal.load().stream().map(TurnMessage::type).toList();
    }

    private List<TurnMessage> questions() {
        return journal.load().stream().filter(message -> message.type() == Type.INTERRUPTION).toList();
    }

    @Test
    void what_a_call_asks_is_a_message_of_the_journal_and_the_outcome_lists_the_journals_open_questions() {
        model.answer(calls(deleteCall("c1")));

        TurnOutcome outcome = loop().run(turn, TurnMessage.user("Clean up."));

        assertThat(outcome.status()).isEqualTo(TurnOutcome.Status.INTERRUPTED);
        assertThat(types()).containsExactly(Type.USER, Type.TOOL_CALL, Type.TOOL_DISPATCHED, Type.INTERRUPTION);
        assertThat(questions()).singleElement().satisfies(question -> {
            assertThat(question.id()).isNotNull();
            assertThat(question.turnId()).isEqualTo(TurnId.of("t1"));
            assertThat(question.callId()).contains("c1");
            assertThat(question.interruptionKind()).contains(Interruption.TOOL_APPROVAL);
            assertThat(question.interruptionAnswer()).isEmpty();
        });
        assertThat(outcome.interruptions()).isEqualTo(TurnHistory.openInterruptions(SESSION, journal.load()))
                .extracting(Interruption::id).containsExactly("c1");
        assertThat(outcome.waitingFor()).containsExactly("c1");
        assertThat(deletions).hasValue(0);
    }

    @Test
    void the_answer_is_written_onto_the_question_and_the_call_runs_with_it() {
        model.answer(calls(deleteCall("c1"))).answer(TurnMessage.assistant("Done."));
        AgentLoop loop = loop();
        loop.run(turn, TurnMessage.user("Clean up."));
        String questionId = questions().getFirst().id();

        TurnOutcome outcome = loop.resume(turn, List.of(InterruptionAnswer.approve("c1")));

        assertThat(outcome.status()).isEqualTo(TurnOutcome.Status.COMPLETED);
        assertThat(outcome.interruptions()).isEmpty();
        // Handed on a second time with its answer, behind a marker of its own.
        assertThat(types()).containsExactly(Type.USER, Type.TOOL_CALL, Type.TOOL_DISPATCHED, Type.INTERRUPTION,
                Type.TOOL_DISPATCHED, Type.TOOL_RESULT, Type.ASSISTANT);
        assertThat(questions()).singleElement().satisfies(question -> {
            assertThat(question.id()).isEqualTo(questionId);
            assertThat(question.interruptionAnswer()).contains(InterruptionAnswer.approve("c1"));
            assertThat(question.interruptionAnsweredAt()).isPresent();
            assertThat(question.interruptionTimedOut()).isFalse();
        });
        TurnMessage result = TurnHistory.resultOf(journal.load(), "c1").orElseThrow();
        assertThat(result.text()).isEqualTo("deleted a.tmp");
        assertThat(result.duration()).isPresent();
        assertThat(deletions).hasValue(1);
        // Told when it was asked and again, under the same id, with its answer on it.
        assertThat(events).filteredOn(TurnStreamEvent.MessageWritten.class::isInstance)
                .extracting(event -> ((TurnStreamEvent.MessageWritten) event).message())
                .filteredOn(message -> questionId.equals(message.id()))
                .extracting(message -> message.interruptionAnswer().isPresent()).containsExactly(false, true);
    }

    @Test
    void nothing_of_a_question_reaches_the_model() {
        model.answer(calls(deleteCall("c1"))).answer(TurnMessage.assistant("Done."));
        AgentLoop loop = loop();
        loop.run(turn, TurnMessage.user("Clean up."));

        loop.resume(turn, List.of(InterruptionAnswer.approve("c1")));

        assertThat(model.askedWith.getLast()).extracting(TurnMessage::type)
                .containsExactly(Type.USER, Type.TOOL_CALL, Type.TOOL_RESULT);
    }

    @Test
    void the_first_answer_is_the_one_that_counts_and_a_second_one_is_refused() {
        model.answer(calls(deleteCall("c1"), ToolCall.of("c2", "delete_file", Map.of("path", "b.tmp"))));
        AgentLoop loop = loop();
        loop.run(turn, TurnMessage.user("Clean up."));

        TurnOutcome outcome = loop.resume(turn, List.of(InterruptionAnswer.approve("c1")));

        assertThat(outcome.interruptions()).extracting(Interruption::id).containsExactly("c2");
        assertThatThrownBy(() -> loop.resume(turn, List.of(InterruptionAnswer.reject("c1", "no"))))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("c1");
        assertThat(questions().getFirst().interruptionAnswer()).contains(InterruptionAnswer.approve("c1"));
        assertThat(deletions).hasValue(1);
    }

    @Test
    void an_answer_of_the_wrong_kind_or_to_a_call_that_asked_nothing_is_refused_and_none_of_the_answers_is_written() {
        model.answer(calls(deleteCall("c1"), ToolCall.of("c2", "delete_file", Map.of("path", "b.tmp"))));
        AgentLoop loop = loop();
        loop.run(turn, TurnMessage.user("Clean up."));
        List<TurnMessage> before = journal.load();

        assertThatThrownBy(() -> loop.resume(turn, List.of(InterruptionAnswer.text("c1", "go ahead"))))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("approval");
        assertThatThrownBy(() -> loop.resume(turn, List.of(InterruptionAnswer.approve("c1"), InterruptionAnswer.approve("c9"))))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("c9");

        assertThat(journal.load()).isEqualTo(before);
        assertThat(deletions).hasValue(0);
    }

    @Test
    void a_call_that_asks_twice_is_answered_twice_under_its_id_and_the_last_reply_is_its_result() {
        model.answer(calls(ToolCall.of("c1", "deploy", Map.of()))).answer(TurnMessage.assistant("Deployed."));
        AgentLoop loop = loop();

        TurnOutcome approval = loop.run(turn, TurnMessage.user("Deploy."));
        assertThat(approval.interruptions()).singleElement().extracting(Interruption::kind).isEqualTo(Interruption.TOOL_APPROVAL);

        TurnOutcome question = loop.resume(turn, List.of(InterruptionAnswer.approve("c1")));
        assertThat(question.status()).isEqualTo(TurnOutcome.Status.INTERRUPTED);
        assertThat(question.interruptions()).singleElement().satisfies(asked -> {
            assertThat(asked.id()).isEqualTo("c1");
            assertThat(asked.question()).contains("Which stage?");
        });
        assertThatThrownBy(() -> loop.resume(turn, List.of(InterruptionAnswer.approve("c1"))))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("reply");

        TurnOutcome done = loop.resume(turn, List.of(InterruptionAnswer.text("c1", "staging")));

        assertThat(done.status()).isEqualTo(TurnOutcome.Status.COMPLETED);
        assertThat(types()).containsExactly(Type.USER, Type.TOOL_CALL, Type.TOOL_DISPATCHED, Type.INTERRUPTION,
                Type.TOOL_DISPATCHED, Type.INTERRUPTION, Type.TOOL_DISPATCHED, Type.TOOL_RESULT, Type.ASSISTANT);
        assertThat(questions()).extracting(asked -> asked.interruptionKind().orElseThrow())
                .containsExactly(Interruption.TOOL_APPROVAL, Interruption.USER_INPUT);
        assertThat(TurnHistory.resultOf(journal.load(), "c1").orElseThrow().text()).isEqualTo("staging");
    }

    @Test
    void a_call_somebody_refused_is_refused_at_once_when_the_model_asks_for_it_again_in_the_turn() {
        model.answer(calls(deleteCall("c1"))).answer(calls(deleteCall("c2"))).answer(TurnMessage.assistant("Left it."));
        AgentLoop loop = loop();
        loop.run(turn, TurnMessage.user("Clean up."));

        TurnOutcome outcome = loop.resume(turn, List.of(InterruptionAnswer.reject("c1", "keep it")));

        assertThat(outcome.status()).isEqualTo(TurnOutcome.Status.COMPLETED);
        assertThat(questions()).hasSize(1);
        TurnMessage again = TurnHistory.resultOf(journal.load(), "c2").orElseThrow();
        assertThat(again.failed()).isTrue();
        assertThat(again.text()).isEqualTo(TurnHistory.resultOf(journal.load(), "c1").orElseThrow().text())
                .startsWith("The user did not approve this call: keep it.");
        assertThat(deletions).hasValue(0);
    }

    @Test
    void a_loop_made_anew_goes_on_from_the_journal_after_an_answer() {
        model.answer(calls(deleteCall("c1"))).answer(TurnMessage.assistant("Done."));
        TurnOutcome waiting = loop().run(turn, TurnMessage.user("Clean up."));

        // Another process: a loop that never saw the turn, the same journal, the questions the journal lists.
        AgentLoop afterRestart = loop();
        List<Interruption> open = TurnHistory.openInterruptions(SESSION, TurnHistory.currentTurn(journal.load()));
        TurnOutcome outcome = afterRestart.resume(new TurnContext(TurnId.of("t1"), SESSION, journal, event -> { },
                List::of, List.of()), List.of(InterruptionAnswer.approve(open.getFirst().id())));

        assertThat(open).isEqualTo(waiting.interruptions());
        assertThat(outcome.status()).isEqualTo(TurnOutcome.Status.COMPLETED);
        assertThat(outcome.text()).isEqualTo("Done.");
        assertThat(deletions).hasValue(1);
    }

    @Test
    void a_turn_resumed_without_an_answer_still_waits_with_the_same_question() {
        model.answer(calls(deleteCall("c1")));
        AgentLoop loop = loop();
        TurnOutcome waiting = loop.run(turn, TurnMessage.user("Clean up."));

        TurnOutcome again = loop().resume(turn, List.of());

        assertThat(again.status()).isEqualTo(TurnOutcome.Status.INTERRUPTED);
        assertThat(again.interruptions()).isEqualTo(waiting.interruptions());
        assertThat(questions()).hasSize(1);
        assertThat(deletions).hasValue(0);
    }

    @Test
    void a_call_that_broke_off_after_its_approval_is_closed_as_lost_and_does_not_run_a_second_time() {
        model.answer(calls(deleteCall("c1"))).answer(TurnMessage.assistant("It broke off."));
        loop().run(turn, TurnMessage.user("Clean up."));
        // The process died after the answer was written and the call handed on, before the tool came back.
        InterruptionAnswer approval = InterruptionAnswer.approve("c1");
        approval.writeOnto(TurnHistory.questionFor(journal.load(), approval).orElseThrow(), false,
                journal::updateMessageMetadata);
        journal.append(List.of(TurnMessage.dispatched("c1").inTurn(TurnId.of("t1"))));

        TurnOutcome outcome = loop().resume(turn, List.of());

        assertThat(outcome.status()).isEqualTo(TurnOutcome.Status.COMPLETED);
        TurnMessage result = TurnHistory.resultOf(journal.load(), "c1").orElseThrow();
        assertThat(result.failed()).isTrue();
        assertThat(result.text()).startsWith("Error: tool call was interrupted before completion");
        assertThat(deletions).hasValue(0);
    }
}
