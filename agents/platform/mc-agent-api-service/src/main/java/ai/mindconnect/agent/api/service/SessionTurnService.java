package ai.mindconnect.agent.api.service;

import java.util.List;
import java.util.Optional;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.session.domain.AnswerDelivery;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnRequest;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.agent.session.port.in.TurnListener;
import ai.mindconnect.agent.session.port.in.TurnService;

/**
 * The turns of a managed session as voice addresses them: by the session, and
 * a question a tool call asks by that call. The REST API and the chat work on
 * the session's handle instead.
 */
public class SessionTurnService {

    private final PluginRegistry registry;

    public SessionTurnService(PluginRegistry registry) {
        this.registry = registry;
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
    public Optional<TurnId> findUnfinishedTurn(SessionId sessionId) {
        return registry.get(TurnService.class).findUnfinishedTurn(sessionId).map(Turn::id);
    }

    /**
     * What waits for an answer in the session and in the sessions beneath it — also a sub-agent's
     * that runs in the background, after the turn that started it has ended.
     */
    public List<Interruption> getOpenInterruptions(SessionId sessionId) {
        return registry.get(TurnService.class).getOpenInterruptions(sessionId);
    }

    /**
     * Answers what a tool call of the session tree asks, and its turn goes on. The answer goes to
     * the turn whose call waits, which is a sub-agent's when one of them asks.
     *
     * @return the turns that took the answer; or, under {@link AnswerDelivery#notDelivered()}, the answer
     *         because nothing waits under that id — somebody answered first, the approval time limit
     *         rejected the call, its turn has ended, or no such call asked
     * @throws ConflictException if the question is of another kind than the answer; it stays open
     */
    public AnswerDelivery submitResume(SessionId sessionId, InterruptionAnswer answer) {
        return ConflictException.requireRightKind(
                registry.get(TurnService.class).submitResume(sessionId, List.of(answer)), answer);
    }
}
