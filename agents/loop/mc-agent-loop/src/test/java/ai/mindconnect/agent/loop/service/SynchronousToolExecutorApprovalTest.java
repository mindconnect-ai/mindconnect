package ai.mindconnect.agent.loop.service;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.PermissionMode;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.PermissionEffect;
import ai.mindconnect.agent.loop.domain.PermissionRule;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.ToolResult;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.loop.port.out.ToolResolver;

/** A call that needs approval waits as an interruption of its own kind and runs only once allowed. */
class SynchronousToolExecutorApprovalTest {

    private final AtomicInteger deletions = new AtomicInteger();
    private final ToolResolver plain = ToolResolver.of(List.of(
            Tool.of(new ToolDefinition("list_files", "Lists.", Map.of()), arguments -> "a.tmp"),
            Tool.of(new ToolDefinition("delete_file", "Deletes.", Map.of()), arguments -> {
                deletions.incrementAndGet();
                return "deleted " + arguments.get("path");
            })));
    private final SynchronousToolExecutor executor = new SynchronousToolExecutor(plain, task -> {
        throw new IllegalArgumentException("no agents here");
    }, name -> ToolPermission.decide(List.of(PermissionRule.ask("delete_file")), PermissionMode.DEFAULT, ToolBinding.of(name), () -> false));

    @Test
    void aCallThatNeedsNoApprovalRunsAtOnce() {
        executor.execute(TurnId.of("r1"), SessionId.of("s1"), call("c1", "list_files"));

        assertThat(executor.result(SessionId.of("s1"), "c1")).usingRecursiveComparison().ignoringFields("durationMs").isEqualTo(ToolResult.ok("a.tmp"));
        assertThat(executor.waitingInterruptions(TurnId.of("r1"))).isEmpty();
    }

    @Test
    void aCallThatNeedsApprovalWaitsAndDoesNotRun() {
        executor.execute(TurnId.of("r1"), SessionId.of("s1"), call("c1", "delete_file"));

        assertThat(executor.result(SessionId.of("s1"), "c1")).isInstanceOf(ToolResult.Running.class);
        assertThat(executor.waitingInterruptions(TurnId.of("r1"))).singleElement().satisfies(waiting -> {
            assertThat(waiting.id()).isEqualTo("c1");
            assertThat(waiting.kind()).isEqualTo(Interruption.TOOL_APPROVAL);
            assertThat(waiting.turnId()).isEqualTo(TurnId.of("r1"));
            assertThat(waiting.sessionId()).isEqualTo(SessionId.of("s1"));
        });
        assertThat(deletions).hasValue(0);
    }

    @Test
    void anApprovedCallRunsAndItsResultIsThere() {
        executor.execute(TurnId.of("r1"), SessionId.of("s1"), call("c1", "delete_file"));

        executor.answer(InterruptionAnswer.approve("c1"));

        assertThat(executor.result(SessionId.of("s1"), "c1")).usingRecursiveComparison().ignoringFields("durationMs").isEqualTo(ToolResult.ok("deleted a.tmp"));
        assertThat(executor.waitingInterruptions(TurnId.of("r1"))).isEmpty();
        assertThat(deletions).hasValue(1);
    }

    @Test
    void aDeniedCallFailsWithTheReasonAndNeverRuns() {
        executor.execute(TurnId.of("r1"), SessionId.of("s1"), call("c1", "delete_file"));

        executor.answer(InterruptionAnswer.reject("c1", "keep it"));

        assertThat(executor.result(SessionId.of("s1"), "c1"))
                .usingRecursiveComparison().ignoringFields("durationMs").isEqualTo(ToolResult.failed(
                        "The user did not approve this call: keep it. Do not request it again; go on without it, "
                                + "or ask the user what to do instead."));
        assertThat(deletions).hasValue(0);
    }

    @Test
    void the_same_call_again_in_the_same_turn_is_refused_without_asking() {
        executor.execute(TurnId.of("r1"), SessionId.of("s1"), call("c1", "delete_file"));
        executor.answer(InterruptionAnswer.reject("c1", ""));

        executor.execute(TurnId.of("r1"), SessionId.of("s1"), call("c2", "delete_file"));
        executor.execute(TurnId.of("r1"), SessionId.of("s1"), ToolCall.of("c3", "delete_file", Map.of("path", "b.tmp")));
        executor.execute(TurnId.of("r2"), SessionId.of("s1"), call("c4", "delete_file"));

        assertThat(executor.result(SessionId.of("s1"), "c2")).usingRecursiveComparison().ignoringFields("durationMs")
                .isEqualTo(executor.result(SessionId.of("s1"), "c1"));
        assertThat(executor.waitingInterruptions(TurnId.of("r1"))).extracting(Interruption::id).containsExactly("c3");
        assertThat(executor.waitingInterruptions(TurnId.of("r2"))).extracting(Interruption::id).containsExactly("c4");
    }

    @Test
    void a_tool_approved_for_good_is_not_asked_about_again() {
        executor.execute(TurnId.of("r1"), SessionId.of("s1"), call("c1", "delete_file"));
        executor.answer(InterruptionAnswer.approveForSession("c1"));

        executor.execute(TurnId.of("r1"), SessionId.of("s1"), call("c2", "delete_file"));

        assertThat(executor.result(SessionId.of("s1"), "c2")).usingRecursiveComparison().ignoringFields("durationMs").isEqualTo(ToolResult.ok("deleted a.tmp"));
    }

    @Test
    void a_tool_that_asks_every_time_is_asked_about_again_after_approved_for_good() {
        SynchronousToolExecutor everyTime = new SynchronousToolExecutor(plain, task -> {
            throw new IllegalArgumentException("no agents here");
        }, name -> ToolPermission.decide(List.of(PermissionRule.ask("delete_file")), PermissionMode.DEFAULT, ToolBinding.of(name), () -> false));
        everyTime.execute(TurnId.of("r1"), SessionId.of("s1"), call("c1", "delete_file"));
        everyTime.answer(InterruptionAnswer.approveForSession("c1"));

        everyTime.execute(TurnId.of("r1"), SessionId.of("s1"), call("c2", "delete_file"));

        assertThat(everyTime.result(SessionId.of("s1"), "c1")).usingRecursiveComparison().ignoringFields("durationMs").isEqualTo(ToolResult.ok("deleted a.tmp"));
        assertThat(everyTime.result(SessionId.of("s1"), "c2")).isInstanceOf(ToolResult.Running.class);
        assertThat(deletions).hasValue(1);
    }

    @Test
    void an_ask_beats_an_allow_for_every_tool_whatever_their_order() {
        SynchronousToolExecutor asking = new SynchronousToolExecutor(plain, task -> {
            throw new IllegalArgumentException("no agents here");
        }, name -> ToolPermission.decide(List.of(PermissionRule.allow(PermissionRule.ANY), PermissionRule.ask("delete_file")), PermissionMode.DEFAULT, ToolBinding.of(name), () -> false));

        asking.execute(TurnId.of("r1"), SessionId.of("s1"), call("c1", "delete_file"));
        asking.execute(TurnId.of("r1"), SessionId.of("s1"), call("c2", "list_files"));

        assertThat(asking.result(SessionId.of("s1"), "c1")).isInstanceOf(ToolResult.Running.class);
        assertThat(asking.result(SessionId.of("s1"), "c2")).usingRecursiveComparison().ignoringFields("durationMs").isEqualTo(ToolResult.ok("a.tmp"));
    }

    @Test
    void what_holds_for_unruled_tools_does_not_touch_a_tool_a_rule_covers() {
        SynchronousToolExecutor askingUnruled = new SynchronousToolExecutor(plain, task -> {
            throw new IllegalArgumentException("no agents here");
        }, name -> ToolPermission.decide(List.of(PermissionRule.allow("delete_file")), PermissionMode.ASK, ToolBinding.of(name), () -> false));

        askingUnruled.execute(TurnId.of("r1"), SessionId.of("s1"), call("c1", "delete_file"));
        askingUnruled.execute(TurnId.of("r1"), SessionId.of("s1"), call("c2", "list_files"));

        assertThat(askingUnruled.result(SessionId.of("s1"), "c1")).isInstanceOfSatisfying(ToolResult.Finished.class, finished -> {
            assertThat(finished.output()).isEqualTo("deleted a.tmp");
            assertThat(finished.failed()).isFalse();
        });
        assertThat(askingUnruled.result(SessionId.of("s1"), "c2")).isInstanceOf(ToolResult.Running.class);
    }

    @Test
    void a_reply_in_words_is_no_answer_to_an_approval_which_stays_open() {
        executor.execute(TurnId.of("r1"), SessionId.of("s1"), call("c1", "delete_file"));

        assertThatThrownBy(() -> executor.answer(InterruptionAnswer.text("c1", "go ahead")))
                .isInstanceOf(IllegalArgumentException.class);

        assertThat(executor.waitingInterruptions(TurnId.of("r1"))).extracting(Interruption::id).containsExactly("c1");
        assertThat(executor.result(SessionId.of("s1"), "c1")).isInstanceOf(ToolResult.Running.class);
        assertThat(deletions).hasValue(0);
    }

    @Test
    void onlyAWaitingCallCanBeDecided() {
        assertThatThrownBy(() -> executor.answer(InterruptionAnswer.approve("c9")))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void a_refusal_is_forgotten_when_its_turn_ends() {
        executor.execute(TurnId.of("r1"), SessionId.of("s1"), call("c1", "delete_file"));
        executor.answer(InterruptionAnswer.reject("c1", ""));

        executor.turnEnded(TurnId.of("r1"));
        executor.execute(TurnId.of("r1"), SessionId.of("s1"), call("c2", "delete_file"));

        assertThat(executor.result(SessionId.of("s1"), "c2")).isInstanceOf(ToolResult.Running.class);
    }

    @Test
    void cancellingTheTurnDropsItsWaitingCalls() {
        executor.execute(TurnId.of("r1"), SessionId.of("s1"), call("c1", "delete_file"));

        executor.cancel(TurnId.of("r1"));

        assertThat(executor.waitingInterruptions(TurnId.of("r1"))).isEmpty();
        assertThat(deletions).hasValue(0);
    }

    private static ToolCall call(String callId, String name) {
        return ToolCall.of(callId, name, Map.of("path", "a.tmp"));
    }
}
