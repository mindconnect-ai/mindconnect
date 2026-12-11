package ai.mindconnect.agentrest.service;

import java.util.List;
import java.util.Optional;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.ContentPart;
import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.session.domain.AnswerDelivery;
import ai.mindconnect.agent.session.domain.Steering;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnRequest;
import ai.mindconnect.agent.session.domain.WaitingMessage;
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
        return submit(TurnRequest.of(sessionId, input), listener);
    }

    /**
     * Starts the turn {@code request} asks for, on the agent its session keeps — for a caller that knows
     * more of the input than its parts, which the request's metadata keeps on the user's message.
     *
     * @param listener who hears the turn; {@link TurnListener#NOBODY} where a session listener does
     */
    public TurnId submit(TurnRequest request, TurnListener listener) {
        return registry.get(TurnService.class).submit(request, listener);
    }

    /** The session's turn that runs or waits to run; empty when the session is idle. */
    public Optional<TurnId> unfinished(SessionId sessionId) {
        return registry.get(TurnService.class).findUnfinishedTurn(sessionId).map(Turn::id);
    }

    /**
     * Says {@code content} into the session's turn that has not ended, as {@link TurnService#steer} does.
     *
     * @return {@link Steering#TURN_NOT_RUNNING} also when no turn runs in the session: the message is
     *         then the caller's to {@link #submit}
     */
    public Steering steer(SessionId sessionId, List<ContentPart> content) {
        TurnService turnService = registry.get(TurnService.class);
        return turnService.findUnfinishedTurn(sessionId).map(turn -> turnService.steer(turn.id(), content))
                .orElse(Steering.TURN_NOT_RUNNING);
    }

    /** What waits in the session to be taken up, oldest first ({@link TurnService#getWaitingMessages}). */
    public List<WaitingMessage> getWaitingMessages(SessionId sessionId) {
        return registry.get(TurnService.class).getWaitingMessages(sessionId);
    }

    /** Whether the waiting message was taken back ({@link TurnService#withdrawMessage}). */
    public boolean withdrawMessage(SessionId sessionId, String messageId) {
        return registry.get(TurnService.class).withdrawMessage(sessionId, messageId);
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
        if (delivery.notDelivered().getFirst().reason() == AnswerDelivery.NotDelivered.Reason.WRONG_KIND) {
            throw new ConflictException(ConflictJson.Code.WRONG_KIND, answer.decidesApproval()
                    ? "Call " + answer.interruptionId() + " asks for a reply in words, not for a decision"
                    : "Call " + answer.interruptionId() + " asks for a decision, not for a reply in words");
        }
        return AnswerDeliveryJson.notDelivered();
    }
}
