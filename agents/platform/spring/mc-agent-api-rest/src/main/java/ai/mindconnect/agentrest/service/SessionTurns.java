package ai.mindconnect.agentrest.service;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.ContentPart;
import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.management.domain.ManagedMessage;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.session.domain.AnswerDelivery;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnRequest;
import ai.mindconnect.agentrest.dto.AnswerDeliveryJson;
import ai.mindconnect.agentrest.dto.ConflictJson;
import org.springframework.stereotype.Service;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.agent.session.port.in.TurnListener;
import ai.mindconnect.agent.session.port.in.TurnService;

/**
 * The turns of a managed session, as the REST API and the chat page address
 * them: by the session, and a question a tool call asks by that call. The
 * runtime addresses a turn by its own id; this is where the one is looked up
 * from the other.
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
        return registry.get(TurnService.class).submit(new TurnRequest(sessionId, input, Map.of()), listener);
    }

    /** The session's turn that runs or waits to run; empty when the session is idle. */
    public Optional<TurnId> unfinished(SessionId sessionId) {
        return registry.get(TurnService.class).findUnfinishedTurn(sessionId).map(Turn::id);
    }

    /** Whether there was a turn to cancel. */
    public boolean cancel(SessionId sessionId) {
        Optional<Turn> running = registry.get(TurnService.class).findUnfinishedTurn(sessionId);
        running.ifPresent(turn -> registry.get(TurnService.class).cancel(turn.id()));
        return running.isPresent();
    }

    /**
     * What waits for an answer in the session and in the sessions beneath it — also a sub-agent's
     * that runs in the background, after the turn that started it has ended.
     */
    public List<Interruption> open(SessionId sessionId) {
        return registry.get(TurnService.class).getOpenInterruptions(sessionId);
    }

    /**
     * When the question was asked: when its message was kept in the session of the call that asks;
     * empty where that session no longer holds it.
     */
    public Optional<Instant> requestedAt(Interruption open) {
        return registry.get(SessionManagement.class).getMessages(open.sessionId()).stream()
                .filter(kept -> kept.message().type() == TurnMessage.Type.INTERRUPTION
                        && kept.message().callId().filter(open.id()::equals).isPresent())
                .reduce((earlier, later) -> later)
                .map(ManagedMessage::sentAt);
    }

    /**
     * Answers what a tool call of the session tree asks, and its turn goes on. The answer goes to
     * the turn whose call waits, which is a sub-agent's when one of them asks.
     *
     * @return the turns that took the answer, or that it was not delivered because nothing waits
     *         under that id — somebody answered first, the approval time limit rejected the call,
     *         its turn has ended, or no such call asked
     * @throws ConflictException if the question is of another kind than the answer; it stays open
     */
    public AnswerDeliveryJson submitResume(SessionId sessionId, InterruptionAnswer answer) {
        AnswerDelivery delivery = registry.get(TurnService.class).submitResume(sessionId, List.of(answer));
        if (delivery.notDelivered().isEmpty()) {
            return AnswerDeliveryJson.delivered(delivery.turns());
        }
        // Read after the answer was passed over: a question still listed then was not answered meanwhile.
        boolean ofAnotherKind = open(sessionId).stream().anyMatch(open -> open.id().equals(answer.interruptionId())
                && open.toolApproval().isPresent() != answer.decidesApproval());
        if (ofAnotherKind) {
            throw new ConflictException(ConflictJson.Code.WRONG_KIND, answer.decidesApproval()
                    ? "Call " + answer.interruptionId() + " asks for a reply in words, not for a decision"
                    : "Call " + answer.interruptionId() + " asks for a decision, not for a reply in words");
        }
        return AnswerDeliveryJson.notDelivered();
    }
}
