package ai.mindconnect.agentrest.service;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.ContentPart;
import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.session.domain.AnswerDelivery;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnRequest;
import org.springframework.stereotype.Service;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.agent.session.port.in.TurnListener;
import ai.mindconnect.agent.session.port.in.TurnService;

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

    /**
     * Starts a turn in the session, on the agent the session keeps.
     *
     * @param listener who hears the turn; {@link TurnListener#NOBODY} where a session listener does
     */
    public TurnId submit(SessionId sessionId, List<ContentPart> input, TurnListener listener) {
        return registry.get(SessionManagement.class).submit(new TurnRequest(sessionId, input, Map.of()), listener);
    }

    /** The session's turn that runs or waits to run; empty when the session is idle. */
    public Optional<TurnId> unfinished(SessionId sessionId) {
        return registry.get(TurnService.class).unfinishedTurn(sessionId).map(Turn::id);
    }

    /** Whether there was a turn to cancel. */
    public boolean cancel(SessionId sessionId) {
        Optional<Turn> running = registry.get(TurnService.class).unfinishedTurn(sessionId);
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
     * @return the turn that took the answer: the session's own where it waits for the call, else
     *         the turn that asked — a sub-agent's in the background; empty where the answer was
     *         not delivered: somebody answered first, the approval time limit rejected the call,
     *         its turn has ended, or no such call asked
     */
    public Optional<TurnId> answerApproval(SessionId sessionId, String callId, boolean approved, boolean forSession) {
        AnswerDelivery delivery = registry.get(TurnService.class)
                .answer(sessionId, List.of(InterruptionAnswer.approval(callId, approved, forSession)), TurnListener.NOBODY);
        // The turns also name those that took an approval for the session beside this one.
        return delivery.notDelivered().isEmpty() ? delivery.turns().stream().findFirst() : Optional.empty();
    }
}
