package ai.mindconnect.agent.starter.workflow;

import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicReference;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.TurnFailure;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnId;
import ai.mindconnect.agent.session.domain.TurnRequest;
import ai.mindconnect.agent.session.port.in.SessionService;
import ai.mindconnect.agent.session.port.in.SubscribedStarter;
import ai.mindconnect.agent.session.port.in.TurnService;
import ai.mindconnect.agent.tools.workflow.WorkflowAgentCalls;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * A turn of the runtime as an agent-call step waits for it: its first
 * outcome is the answer, the questions it stopped for, or its failure. The
 * step is told about a stop as well as about an end, because nobody answers
 * an approval inside a workflow and the turn would otherwise wait for good;
 * a sub-agent in the background that asks is no stop of the turn.
 */
final class RuntimeChatTurn implements WorkflowAgentCalls.PendingAnswer {

    private final PluginRegistry registry;
    private final TurnId turnId;
    private final CompletableFuture<WorkflowAgentCalls.Outcome> outcome;

    /** Submits the message as a turn of the session and follows it. */
    RuntimeChatTurn(PluginRegistry registry, SessionId session, String message) {
        this.registry = registry;
        TurnService turnService = registry.get(TurnService.class);
        AtomicReference<TurnId> submitted = new AtomicReference<>();
        // Nothing to hear on the way: the step wants the turn as it stands still.
        CompletableFuture<Turn> stopped = new SubscribedStarter(registry.get(SessionService.class), turnService)
                .follow(session, event -> { }, () -> {
                    submitted.set(turnService.submit(TurnRequest.text(session, message)));
                    return Optional.of(submitted.get());
                }).orElseThrow();
        this.turnId = submitted.get();
        this.outcome = stopped.thenApply(RuntimeChatTurn::outcomeOf);
    }

    private static WorkflowAgentCalls.Outcome outcomeOf(Turn turn) {
        if (turn.waitsForAnswer()) {
            // The tools whose calls wait, its own and those of the sub-agents it waits for.
            return new WorkflowAgentCalls.Outcome(null,
                    turn.interruptions().stream().map(asked -> asked.call().toolName()).toList());
        }
        return switch (turn.status()) {
            case COMPLETED -> new WorkflowAgentCalls.Outcome(turn.text(), List.of());
            case FAILED -> throw new IllegalStateException(
                    turn.failure().map(TurnFailure::message).orElse("the turn failed"));
            case CANCELLED -> throw new IllegalStateException(
                    turn.failure().map(TurnFailure::message).orElse("The turn was cancelled"));
            default -> throw new IllegalStateException(
                    "the turn ended " + turn.status().name().toLowerCase(Locale.ROOT));
        };
    }

    @Override
    public CompletableFuture<WorkflowAgentCalls.Outcome> outcome() {
        return outcome;
    }

    @Override
    public void cancel() {
        registry.get(TurnService.class).cancel(turnId);
    }
}
