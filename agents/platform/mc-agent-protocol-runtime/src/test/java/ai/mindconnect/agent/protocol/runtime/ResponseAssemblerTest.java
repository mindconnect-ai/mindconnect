package ai.mindconnect.agent.protocol.runtime;

import ai.mindconnect.agent.loop.domain.AgentDefinition;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.StreamEvent;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.TurnOutcome;
import ai.mindconnect.agent.loop.domain.TurnStreamEvent;
import ai.mindconnect.agent.loop.domain.Usage;
import ai.mindconnect.agent.protocol.IncompleteReason;
import ai.mindconnect.agent.protocol.Response;
import ai.mindconnect.agent.protocol.ResponseStatus;
import ai.mindconnect.agent.protocol.event.ResponseEvent;
import ai.mindconnect.agent.protocol.item.ConversationItem;
import ai.mindconnect.agent.protocol.item.ConversationItemRecord;
import ai.mindconnect.agent.session.domain.EventType;
import ai.mindconnect.agent.session.domain.TurnDelta;
import ai.mindconnect.agent.session.domain.TurnEvent;
import ai.mindconnect.agent.session.domain.SessionStreamEvent;
import ai.mindconnect.agent.session.domain.TurnStatus;

/** The whole runtime→protocol translation, offline — no runtime, no LLM. */
class ResponseAssemblerTest {

    private static final String TURN = "turn-1";

    private final ResponseAssembler assembler =
            new ResponseAssembler("resp_1", "conv_1", "sess_1", AgentDefinition.builder()
                    .name("test-agent")
                    .description("Tests.")
                    .instructions("You test.")
                    .model("any")
                    .build());

    private static <T extends StreamEvent> TurnEvent said(EventType<T> type, T payload) {
        return TurnEvent.of(SessionId.of("sess_1"), Optional.of(TurnId.of(TURN)), Optional.empty(), payload);
    }

    private static TurnDelta text(String piece) {
        return new TurnDelta(TurnDelta.Kind.TEXT, SessionId.of("sess_1"), TurnId.of(TURN), Optional.empty(), piece);
    }

    private static TurnDelta thinking(String piece) {
        return new TurnDelta(TurnDelta.Kind.THINKING, SessionId.of("sess_1"), TurnId.of(TURN), Optional.empty(), piece);
    }

    private static TurnEvent written(TurnMessage message) {
        return said(EventType.MESSAGE_WRITTEN, new TurnStreamEvent.MessageWritten(message));
    }

    private static TurnEvent called(String callId, String tool, Map<String, Object> arguments) {
        return written(TurnMessage.toolCalls(List.of(ToolCall.of(callId, tool, arguments))));
    }

    private static TurnEvent result(String callId, String tool, String text) {
        return written(TurnMessage.toolResult(callId, tool, text, false));
    }

    /** The turn ends as the engine tells it: what it cost, then that it is over. */
    private static void ended(ResponseAssembler assembler, Usage usage, TurnStatus status,
                              java.util.Optional<TurnOutcome.IncompleteReason> incompleteReason) {
        assembler.accept(said(EventType.TURN_USAGE,
                new TurnStreamEvent.TurnUsage(usage.inputTokens(), usage.outputTokens(), 0, 0)));
        assembler.accept(said(EventType.DONE, new SessionStreamEvent.Done(status, "", incompleteReason, Optional.empty())));
    }

    @Test
    void fullTurn_tokensToolsAndAnswer() {
        assembler.accept(called("c1", "web_search", Map.of("q", "lisbon")));
        assembler.accept(result("c1", "web_search", "3 results"));
        assembler.accept(text("It is "));
        assembler.accept(text("sunny."));
        ended(assembler, Usage.ZERO, TurnStatus.COMPLETED, java.util.Optional.empty());

        Response r = assembler.snapshot();

        assertThat(r.status()).isEqualTo(ResponseStatus.COMPLETED);
        assertThat(r.outputText()).isEqualTo("It is sunny.");
        List<ConversationItem> items = r.output().stream().map(ConversationItemRecord::item).toList();
        assertThat(items).hasSize(3);
        assertThat(items.get(0)).isInstanceOf(ConversationItem.FunctionCall.class);
        assertThat(items.get(1)).isInstanceOf(ConversationItem.FunctionCallOutput.class);
        // call and result are paired under the response's own id:
        assertThat(((ConversationItem.FunctionCall) items.get(0)).callId())
                .isEqualTo(((ConversationItem.FunctionCallOutput) items.get(1)).callId());
        assertThat(r.openFunctionCalls()).isEmpty();
    }

    @Test
    void aTurnThatAnsweredAtItsRoundCapCompletesAndSaysSoInTheMetadata() {
        assembler.accept(text("What I found so far."));
        assembler.accept(said(EventType.DONE, new SessionStreamEvent.Done(TurnStatus.COMPLETED, "What I found so far.",
                Optional.empty(), Optional.of(5))));

        Response r = assembler.snapshot();
        assertThat(r.status()).isEqualTo(ResponseStatus.COMPLETED);
        assertThat(r.outputText()).isEqualTo("What I found so far.");
        assertThat(r.metadata()).containsEntry("mc.roundCap", 5);
    }

    @Test
    void aSteeringMessageBecomesAUserItemWhereItEnteredTheTurn() {
        assembler.accept(text("Checking vendors."));
        assembler.accept(said(EventType.STEERED, new SessionStreamEvent.Steered("m1", "Skip vendor C.")));
        assembler.accept(text("Done without C."));
        ended(assembler, Usage.ZERO, TurnStatus.COMPLETED, java.util.Optional.empty());

        List<ConversationItem> items = assembler.snapshot().output().stream().map(ConversationItemRecord::item).toList();

        assertThat(items).hasSize(3);
        assertThat(items.get(1)).isEqualTo(ConversationItem.Message.user("Skip vendor C."));
    }

    @Test
    void thinkingBecomesAReasoningItemAheadOfTheAnswer() {
        List<ResponseEvent> events = new ArrayList<>();
        assembler.subscribe(0, events::add);
        assembler.accept(thinking("Let me "));
        assembler.accept(thinking("see."));
        assembler.accept(text("42"));
        ended(assembler, Usage.ZERO, TurnStatus.COMPLETED, java.util.Optional.empty());

        Response r = assembler.snapshot();
        List<ConversationItem> items = r.output().stream().map(ConversationItemRecord::item).toList();

        assertThat(items).hasSize(2);
        assertThat(items.get(0)).isEqualTo(new ConversationItem.Reasoning("Let me see.", null));
        assertThat(items.get(1)).isInstanceOf(ConversationItem.Message.class);
        assertThat(r.outputText()).isEqualTo("42");
        assertThat(events.stream().filter(e -> e instanceof ResponseEvent.ReasoningDelta)
                .map(e -> ((ResponseEvent.ReasoningDelta) e).delta()))
                .containsExactly("Let me ", "see.");
        // the reasoning item is done before the text item is added
        List<String> order = events.stream()
                .filter(e -> e instanceof ResponseEvent.OutputItemDone || e instanceof ResponseEvent.OutputItemAdded)
                .map(e -> e.getClass().getSimpleName()).toList();
        assertThat(order).containsExactly("OutputItemAdded", "OutputItemDone", "OutputItemAdded", "OutputItemDone");
    }

    @Test
    void reasoningMidAnswerClosesTheMessageFirst() {
        List<ResponseEvent> events = new ArrayList<>();
        assembler.subscribe(0, events::add);
        assembler.accept(text("Sure. "));
        assembler.accept(thinking("wait"));
        assembler.accept(text("42"));
        ended(assembler, Usage.ZERO, TurnStatus.COMPLETED, java.util.Optional.empty());

        List<ConversationItemRecord> output = assembler.snapshot().output();
        assertThat(output).hasSize(3);
        assertThat(output.get(0).item()).isInstanceOf(ConversationItem.Message.class);
        assertThat(output.get(1).item()).isEqualTo(new ConversationItem.Reasoning("wait", null));
        assertThat(output.get(2).item()).isInstanceOf(ConversationItem.Message.class);
        // every item is announced and finished at one and the same index
        List<Long> added = events.stream().filter(e -> e instanceof ResponseEvent.OutputItemAdded)
                .map(e -> ((ResponseEvent.OutputItemAdded) e).entry().seq()).toList();
        List<Long> done = events.stream().filter(e -> e instanceof ResponseEvent.OutputItemDone)
                .map(e -> ((ResponseEvent.OutputItemDone) e).entry().seq()).toList();
        assertThat(added).containsExactly(1L, 2L, 3L);
        assertThat(done).isEqualTo(added);
    }

    @Test
    void subAgentBecomesAgentCallPair() {
        assembler.subAgentStarted("turn-2", "researcher", "sub-session");
        assembler.subAgentStarted("turn-2", "researcher", "sub-session");   // heard again with its next event
        assembler.subAgentEnded("turn-2", "X found");
        assembler.accept(text("done"));
        ended(assembler, Usage.ZERO, TurnStatus.COMPLETED, java.util.Optional.empty());

        List<ConversationItem> items = assembler.snapshot().output().stream().map(ConversationItemRecord::item).toList();

        assertThat(items).hasSize(3);
        ConversationItem.AgentCall call = (ConversationItem.AgentCall) items.get(0);
        assertThat(call.agentName()).isEqualTo("researcher");
        assertThat(call.childResponseId()).isEqualTo("sub-session");
        ConversationItem.FunctionCallOutput output = (ConversationItem.FunctionCallOutput) items.get(1);
        assertThat(output.callId()).isEqualTo(call.callId());
        assertThat(output.output()).isEqualTo("X found");
    }

    /** The call that hands the task over is the agent call: it does not show a second time as a function. */
    @Test
    void theCallThatHandsATaskToAnAgentIsNotAFunctionCall() {
        assembler.accept(called("c1", "run_agent", Map.of("name", "researcher", "message", "find X")));
        assembler.subAgentStarted("turn-2", "researcher", "sub-session");
        assembler.subAgentEnded("turn-2", "X found");
        assembler.accept(result("c1", "run_agent", "X found"));
        ended(assembler, Usage.ZERO, TurnStatus.COMPLETED, java.util.Optional.empty());

        assertThat(assembler.snapshot().output()).extracting(entry -> entry.item().getClass().getSimpleName())
                .containsExactly("AgentCall", "FunctionCallOutput");
    }

    @Test
    void theCallThatHandsATaskToAnAgentUnderAnAliasIsNotAFunctionCallEither() {
        ResponseAssembler aliasing = new ResponseAssembler("resp_2", "conv_1", "sess_1",
                AgentDefinition.builder()
                        .name("lead")
                        .description("Leads.")
                        .instructions("You lead.")
                        .model("any")
                        .build());
        aliasing.accept(written(TurnMessage.toolCalls(List.of(new ToolCall("c1", "delegate",
                Map.of("name", "researcher", "message", "find X"), "run_agent")))));
        aliasing.subAgentStarted("turn-2", "researcher", "sub-session");
        aliasing.subAgentEnded("turn-2", "X found");
        aliasing.accept(result("c1", "delegate", "X found"));
        ended(aliasing, Usage.ZERO, TurnStatus.COMPLETED, java.util.Optional.empty());

        assertThat(aliasing.snapshot().output()).extracting(entry -> entry.item().getClass().getSimpleName())
                .containsExactly("AgentCall", "FunctionCallOutput");
    }

    @Test
    void anAnswerThatWasNotStreamedIsHeardWhenItIsStored() {
        assembler.accept(written(TurnMessage.assistant("whole answer")));
        ended(assembler, Usage.ZERO, TurnStatus.COMPLETED, java.util.Optional.empty());

        assertThat(assembler.snapshot().outputText()).isEqualTo("whole answer");
    }

    @Test
    void aTurnThatRanOutOfRoundsEndsTheResponseIncomplete() {
        ended(assembler, Usage.of(5, 5), TurnStatus.INCOMPLETE,
                java.util.Optional.of(TurnOutcome.IncompleteReason.MAX_ROUNDS));

        Response r = assembler.snapshot();
        assertThat(r.status()).isEqualTo(ResponseStatus.INCOMPLETE);
        assertThat(r.incompleteReason()).isEqualTo(IncompleteReason.MAX_ROUNDS);
    }

    @Test
    void reviewerRevisionReplacesStreamedText() {
        assembler.accept(text("draft answer"));
        assembler.accept(written(TurnMessage.assistant("reviewed answer")));
        ended(assembler, Usage.ZERO, TurnStatus.COMPLETED, java.util.Optional.empty());

        assertThat(assembler.snapshot().outputText()).isEqualTo("reviewed answer");
    }

    @Test
    void replayDeliversEverythingLiveDeliversRest() {
        List<ResponseEvent> live = new ArrayList<>();
        assembler.accept(text("Hi"));

        assembler.subscribe(0, live::add);              // replay: Created, InProgress, ItemAdded, Delta
        ended(assembler, Usage.ZERO, TurnStatus.COMPLETED, java.util.Optional.empty());       // live: ItemDone, Completed

        assertThat(live).hasSize(6);
        assertThat(live.get(0)).isInstanceOf(ResponseEvent.Created.class);
        assertThat(live.get(3)).isInstanceOf(ResponseEvent.OutputTextDelta.class);
        assertThat(live.get(5)).isInstanceOf(ResponseEvent.Completed.class);
        // seq is strictly increasing across replay and live
        for (int i = 1; i < live.size(); i++) {
            assertThat(live.get(i).seq()).isGreaterThan(live.get(i - 1).seq());
        }
    }

    @Test
    void tokenCountsFromTheTurnReachTheResponse() {
        assembler.accept(text("hi"));
        ended(assembler, Usage.of(1200, 340), TurnStatus.COMPLETED, java.util.Optional.empty());

        Response r = assembler.snapshot();
        assertThat(r.usage().inputTokens()).isEqualTo(1200);
        assertThat(r.usage().outputTokens()).isEqualTo(340);
        assertThat(r.usage().totalTokens()).isEqualTo(1540);
    }

    /** A turn that was cancelled has still been billed: what it cost is told before its end. */
    @Test
    void tokenCountsSurviveACancelledTurn() {
        assembler.accept(said(EventType.TURN_USAGE, new TurnStreamEvent.TurnUsage(500, 40, 0, 0)));
        assembler.accept(said(EventType.CANCELLED, new SessionStreamEvent.Cancelled("The turn was cancelled")));

        Response r = assembler.snapshot();
        assertThat(r.status()).isEqualTo(ResponseStatus.CANCELLED);
        assertThat(r.usage().totalTokens()).isEqualTo(540);
    }

    /**
     * The backlog must be written before any live event, or a reader sees a
     * later delta ahead of an earlier one — and a terminal event that wins
     * the race closes the stream on a backlog never written.
     */
    @Test
    void liveEventsNeverOvertakeTheReplayedBacklog() throws Exception {
        for (int run = 0; run < 50; run++) {
            ResponseAssembler a = new ResponseAssembler("resp_" + run, "conv", "sess", AgentDefinition.builder()
                    .name("agent")
                    .description("Tests.")
                    .instructions("You test.")
                    .model("any")
                    .build());
            for (int i = 0; i < 200; i++) {
                a.accept(text("t" + i));
            }

            List<Long> seen = new ArrayList<>();
            CountDownLatch go = new CountDownLatch(1);
            Thread producer = new Thread(() -> {
                try {
                    go.await();
                } catch (InterruptedException ignored) {
                    Thread.currentThread().interrupt();
                }
                for (int i = 0; i < 50; i++) {
                    a.accept(text("late" + i));
                }
            });
            producer.start();
            go.countDown();
            a.subscribe(0, e -> {
                synchronized (seen) {
                    seen.add(e.seq());
                }
            });
            producer.join();

            assertThat(seen).isSorted();
            assertThat(seen).doesNotHaveDuplicates();
        }
    }

    @Test
    void turnFailureAfterPartialText() {
        assembler.accept(text("partial"));
        assembler.fail("LLM unavailable");

        Response r = assembler.snapshot();
        assertThat(r.status()).isEqualTo(ResponseStatus.FAILED);
        assertThat(r.error().message()).isEqualTo("LLM unavailable");
        assertThat(r.outputText()).isEqualTo("partial");   // flushed, not lost
    }
}
