package ai.mindconnect.agent.loop.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.adapter.memory.InMemoryTurnJournal;
import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.PermissionMode;
import ai.mindconnect.agent.loop.domain.PermissionRule;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolCallState;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.TurnHistory;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.loop.port.out.ToolResolver;

/**
 * A call that needs approval asks before it runs: the question is a message of the journal, the
 * answer is written onto it, and the call runs only once the round hands it on with an approval.
 */
class SynchronousToolExecutorApprovalTest {

    private static final TurnId R1 = TurnId.of("r1");
    private static final SessionId S1 = SessionId.of("s1");

    private final AtomicInteger deletions = new AtomicInteger();
    private final ToolResolver plain = ToolResolver.of(List.of(
            Tool.of(new ToolDefinition("list_files", "Lists.", Map.of()), arguments -> "a.tmp"),
            Tool.of(new ToolDefinition("delete_file", "Deletes.", Map.of()), arguments -> {
                deletions.incrementAndGet();
                return "deleted " + arguments.get("path");
            })));
    private final InMemoryTurnJournal journal = new InMemoryTurnJournal();
    private final SynchronousToolExecutor executor = executor(List.of(PermissionRule.ask("delete_file")), PermissionMode.DEFAULT);

    @Test
    void aCallThatNeedsNoApprovalRunsAtOnce() {
        made(executor, R1, call("c1", "list_files"));

        assertThat(result("c1")).map(TurnMessage::text).contains("a.tmp");
        assertThat(open(R1)).isEmpty();
    }

    @Test
    void aCallThatNeedsApprovalAsksAndDoesNotRun() {
        made(executor, R1, call("c1", "delete_file"));

        assertThat(result("c1")).isEmpty();
        assertThat(open(R1)).singleElement().satisfies(waiting -> {
            assertThat(waiting.id()).isEqualTo("c1");
            assertThat(waiting.kind()).isEqualTo(Interruption.TOOL_APPROVAL);
            assertThat(waiting.turnId()).isEqualTo(R1);
            assertThat(waiting.sessionId()).isEqualTo(S1);
            assertThat(waiting.runsWith()).isEqualTo(Map.of("path", "a.tmp"));
            assertThat(waiting.approvableForSession()).isFalse();
        });
        assertThat(deletions).hasValue(0);
    }

    @Test
    void anApprovedCallRunsAndItsResultIsThere() {
        ToolCall call = call("c1", "delete_file");
        made(executor, R1, call);

        answer(InterruptionAnswer.approve("c1"));
        handOn(executor, R1, call);

        assertThat(result("c1")).map(TurnMessage::text).contains("deleted a.tmp");
        assertThat(result("c1")).map(TurnMessage::failed).contains(false);
        assertThat(result("c1").flatMap(TurnMessage::duration)).isPresent();
        assertThat(open(R1)).isEmpty();
        assertThat(deletions).hasValue(1);
    }

    @Test
    void aDeniedCallFailsWithTheReasonAndNeverRuns() {
        ToolCall call = call("c1", "delete_file");
        made(executor, R1, call);

        answer(InterruptionAnswer.reject("c1", "keep it"));
        handOn(executor, R1, call);

        assertThat(result("c1")).map(TurnMessage::text).contains(
                "The user did not approve this call: keep it. Do not request it again; go on without it, "
                        + "or ask the user what to do instead.");
        assertThat(result("c1")).map(TurnMessage::failed).contains(true);
        assertThat(deletions).hasValue(0);
    }

    @Test
    void an_approved_call_whose_tool_a_rule_denies_by_then_is_refused_and_does_not_run() {
        ToolCall call = call("c1", "delete_file");
        made(executor, R1, call);
        answer(InterruptionAnswer.approve("c1"));

        // A loop made anew over the same journal, with a rule that now denies the tool.
        handOn(executor(List.of(PermissionRule.deny("delete_file")), PermissionMode.DEFAULT), R1, call);

        assertThat(result("c1")).map(TurnMessage::text).contains("Error: delete_file is not permitted here");
        assertThat(result("c1")).map(TurnMessage::failed).contains(true);
        assertThat(open(R1)).isEmpty();
        assertThat(deletions).hasValue(0);
    }

    @Test
    void the_same_call_again_in_the_same_turn_is_refused_without_asking() {
        ToolCall refused = call("c1", "delete_file");
        made(executor, R1, refused);
        answer(InterruptionAnswer.reject("c1", ""));
        handOn(executor, R1, refused);

        made(executor, R1, call("c2", "delete_file"));
        made(executor, R1, ToolCall.of("c3", "delete_file", Map.of("path", "b.tmp")));
        made(executor, TurnId.of("r2"), call("c4", "delete_file"));

        assertThat(result("c2")).map(TurnMessage::text).isEqualTo(result("c1").map(TurnMessage::text));
        assertThat(result("c2")).map(TurnMessage::failed).contains(true);
        assertThat(open(R1)).extracting(Interruption::id).containsExactly("c3");
        assertThat(open(TurnId.of("r2"))).extracting(Interruption::id).containsExactly("c4");
        assertThat(deletions).hasValue(0);
    }

    @Test
    void a_refusal_is_read_from_the_journal_so_an_executor_made_anew_refuses_the_same_call_too() {
        ToolCall refused = call("c1", "delete_file");
        made(executor, R1, refused);
        answer(InterruptionAnswer.reject("c1", ""));
        handOn(executor, R1, refused);

        made(executor(List.of(PermissionRule.ask("delete_file")), PermissionMode.DEFAULT), R1, call("c2", "delete_file"));

        assertThat(result("c2")).map(TurnMessage::failed).contains(true);
        assertThat(open(R1)).isEmpty();
    }

    @Test
    void a_tool_approved_for_good_is_not_asked_about_again_while_the_executor_lives() {
        SynchronousToolExecutor confirming = executor(List.of(), PermissionMode.ASK);
        ToolCall call = call("c1", "delete_file");
        made(confirming, R1, call);
        assertThat(open(R1)).singleElement().satisfies(asked -> assertThat(asked.approvableForSession()).isTrue());
        answer(InterruptionAnswer.approveForSession("c1"));
        handOn(confirming, R1, call);

        made(confirming, R1, call("c2", "delete_file"));

        assertThat(result("c2")).map(TurnMessage::text).contains("deleted a.tmp");
        assertThat(open(R1)).isEmpty();
    }

    @Test
    void a_rejected_call_does_not_run_though_its_tool_was_approved_for_good_beside_it() {
        SynchronousToolExecutor confirming = executor(List.of(), PermissionMode.ASK);
        ToolCall approved = call("c1", "delete_file");
        ToolCall rejected = call("c2", "delete_file");
        made(confirming, R1, approved);
        made(confirming, R1, rejected);
        answer(InterruptionAnswer.approveForSession("c1"));
        answer(InterruptionAnswer.reject("c2", "keep it"));

        handOn(confirming, R1, approved);
        handOn(confirming, R1, rejected);

        assertThat(result("c2")).map(TurnMessage::text).contains(InterruptionAnswer.reject("c2", "keep it").refusal());
        assertThat(result("c2").flatMap(TurnMessage::duration)).isEmpty();
        assertThat(deletions).hasValue(1);
    }

    @Test
    void a_tool_that_asks_every_time_is_asked_about_again_after_approved_for_good() {
        ToolCall call = call("c1", "delete_file");
        made(executor, R1, call);
        answer(InterruptionAnswer.approveForSession("c1"));
        handOn(executor, R1, call);

        made(executor, R1, call("c2", "delete_file"));

        assertThat(result("c1")).map(TurnMessage::text).contains("deleted a.tmp");
        assertThat(open(R1)).extracting(Interruption::id).containsExactly("c2");
        assertThat(deletions).hasValue(1);
    }

    @Test
    void an_ask_beats_an_allow_for_every_tool_whatever_their_order() {
        SynchronousToolExecutor asking = executor(
                List.of(PermissionRule.allow(PermissionRule.ANY), PermissionRule.ask("delete_file")), PermissionMode.DEFAULT);

        made(asking, R1, call("c1", "delete_file"));
        made(asking, R1, call("c2", "list_files"));

        assertThat(open(R1)).extracting(Interruption::id).containsExactly("c1");
        assertThat(result("c2")).map(TurnMessage::text).contains("a.tmp");
    }

    @Test
    void what_holds_for_unruled_tools_does_not_touch_a_tool_a_rule_covers() {
        SynchronousToolExecutor askingUnruled = executor(List.of(PermissionRule.allow("delete_file")), PermissionMode.ASK);

        made(askingUnruled, R1, call("c1", "delete_file"));
        made(askingUnruled, R1, call("c2", "list_files"));

        assertThat(result("c1")).map(TurnMessage::text).contains("deleted a.tmp");
        assertThat(result("c1")).map(TurnMessage::failed).contains(false);
        assertThat(open(R1)).extracting(Interruption::id).containsExactly("c2");
    }

    @Test
    void a_call_whose_approval_is_open_waits_and_is_not_one_to_hand_on() {
        ToolCall call = call("c1", "delete_file");
        made(executor, R1, call);

        assertThat(TurnHistory.stateOf(written(R1), call)).isInstanceOf(ToolCallState.Waits.class);
        assertThat(open(R1)).extracting(Interruption::id).containsExactly("c1");
        assertThat(deletions).hasValue(0);
    }

    private SynchronousToolExecutor executor(List<PermissionRule> rules, PermissionMode mode) {
        return new SynchronousToolExecutor(plain, task -> {
            throw new IllegalArgumentException("no agents here");
        }, name -> ToolPermission.decide(rules, mode, ToolBinding.of(name), () -> false));
    }

    /** The model asks for the call in {@code turn} and the executor is handed it, as a round does. */
    private void made(SynchronousToolExecutor executor, TurnId turn, ToolCall call) {
        journal.append(List.of(TurnMessage.toolCalls(List.of(call)).inTurn(turn)));
        handOn(executor, turn, call);
    }

    /** Hands the call on as it stands: it goes on, or the test asked too early. */
    private void handOn(SynchronousToolExecutor executor, TurnId turn, ToolCall call) {
        executor.execute(turn, S1, call, (ToolCallState.GoesOn) TurnHistory.stateOf(written(turn), call),
                new JournalToolCallListener(journal));
    }

    private void answer(InterruptionAnswer answer) {
        answer.writeOnto(TurnHistory.questionFor(journal.load(), answer).orElseThrow(), false,
                journal::updateMessageMetadata).orElseThrow();
    }

    private List<TurnMessage> written(TurnId turn) {
        return journal.load().stream().filter(message -> turn.equals(message.turnId())).toList();
    }

    private List<Interruption> open(TurnId turn) {
        return TurnHistory.openInterruptions(S1, written(turn));
    }

    private Optional<TurnMessage> result(String callId) {
        return TurnHistory.resultOf(journal.load(), callId);
    }

    private static ToolCall call(String callId, String name) {
        return ToolCall.of(callId, name, Map.of("path", "a.tmp"));
    }
}
