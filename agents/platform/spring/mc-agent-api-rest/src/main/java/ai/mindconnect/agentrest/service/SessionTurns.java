package ai.mindconnect.agentrest.service;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.ContentPart;
import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.management.api.port.in.SessionManagement;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.session.api.domain.Turn;
import ai.mindconnect.agent.session.api.domain.TurnId;
import ai.mindconnect.agent.session.api.domain.TurnRequest;
import org.springframework.stereotype.Service;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.agent.session.api.port.in.SessionService;
import ai.mindconnect.agent.session.api.port.in.TurnService;

/**
 * The turns of a managed session, as the REST API and the chat page address
 * them: by the session, and an approval by its tool call. The runtime
 * addresses a turn by its own id and a question by the interruption's; this
 * is where the one is looked up from the other.
 */
@Service
public class SessionTurns {

    private final PluginRegistry registry;

    public SessionTurns(PluginRegistry registry) {
        this.registry = registry;
    }

    /** Starts a turn in the session, as the agent the session has right now. */
    public TurnId submit(SessionId sessionId, List<ContentPart> input) {
        // A stored agent the session refers to holds as edited since.
        AgentDefinition agent = registry.get(SessionManagement.class).agentOf(sessionId).orElseThrow(() ->
                new IllegalStateException("Session " + sessionId.value() + " has no agent"));
        registry.get(SessionService.class).changeAgent(sessionId, agent);
        return registry.get(TurnService.class).submit(new TurnRequest(sessionId, input, Map.of()));
    }

    /** Whether there was a turn to cancel. */
    public boolean cancel(SessionId sessionId) {
        Optional<Turn> running = registry.get(TurnService.class).runningTurn(sessionId);
        running.ifPresent(turn -> registry.get(TurnService.class).cancel(turn.id()));
        return running.isPresent();
    }

    /**
     * What waits for an answer in the session and in the sessions beneath it — also a sub-agent's
     * that runs in the background, after the turn that started it has ended.
     */
    public List<Interruption> open(SessionId sessionId) {
        return registry.get(TurnService.class).openInterruptions(sessionId);
    }

    /**
     * Answers the approval a tool call waits for, and the turn goes on. The answer goes to the
     * turn whose call waits, which is a sub-agent's when one of them asks.
     *
     * @param forSession with {@code approved}: the tool may run for the rest of the session
     * @return the turn a caller follows from here: the session's own while one runs, else the
     *         turn that was answered; empty for a card that is stale
     */
    public Optional<TurnId> answerApproval(SessionId sessionId, String callId, boolean approved, boolean forSession) {
        TurnService turns = registry.get(TurnService.class);
        Optional<Interruption> asked = turns.openInterruptions(sessionId).stream()
                .filter(interruption -> interruption.call() != null && callId.equals(interruption.call().callId()))
                .findFirst();
        if (asked.isEmpty()) {
            return Optional.empty();
        }
        TurnId waiting = TurnId.of(asked.get().turnId());
        String id = asked.get().id();
        turns.resume(waiting, List.of(!approved ? InterruptionAnswer.reject(id, "")
                : forSession ? InterruptionAnswer.approveAlways(id) : InterruptionAnswer.approve(id)));
        return Optional.of(turns.runningTurn(sessionId).map(Turn::id).orElse(waiting));
    }
}
