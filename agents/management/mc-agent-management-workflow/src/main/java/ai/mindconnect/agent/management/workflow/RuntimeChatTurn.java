package ai.mindconnect.agent.management.workflow;

import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeoutException;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.TurnFailure;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnRequest;
import ai.mindconnect.agent.session.port.in.TurnService;
import ai.mindconnect.agent.tools.workflow.WorkflowAgentCalls;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.agent.session.port.in.TurnListener;

/**
 * A turn of the runtime as an agent-call step waits for it: its first
 * outcome is the answer, the questions it stopped for, or its failure. The
 * step is given a stop as well as an end, because nobody answers
 * an approval inside a workflow and the turn would otherwise wait for good;
 * a sub-agent in the background that asks is no stop of the turn.
 */
final class RuntimeChatTurn implements WorkflowAgentCalls.PendingAnswer {

    private final TurnService turnService;
    private final TurnId turnId;

    /** Submits the message as a turn of the session. */
    RuntimeChatTurn(PluginRegistry registry, SessionId session, String message) {
        this.turnService = registry.get(TurnService.class);
        this.turnId = turnService.submit(TurnRequest.text(session, message), TurnListener.NOBODY);
    }

    @Override
    public WorkflowAgentCalls.Outcome await(Duration timeout) throws TimeoutException {
        Turn turn = turnService.awaitStandstill(turnId, timeout);
        if (!turn.standsStill()) {
            throw new TimeoutException("Turn " + turnId.value() + " still runs");
        }
        return outcomeOf(turn);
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
    public void cancel() {
        turnService.cancel(turnId);
    }
}
