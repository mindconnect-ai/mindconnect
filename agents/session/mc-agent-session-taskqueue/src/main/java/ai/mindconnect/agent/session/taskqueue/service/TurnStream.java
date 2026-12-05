package ai.mindconnect.agent.session.taskqueue.service;

import java.util.Optional;

import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.service.SessionEventHub;
import ai.mindconnect.agent.session.service.SessionEventTranslator;
import ai.mindconnect.taskqueue.TaskQueue;

/**
 * Where the events of a turn are told: to whoever hears the turn and the turns above it. The one
 * place that knows it, for everybody who tells of a turn — the worker that runs it, the task of a
 * call that writes into its session, whoever answers what a call asked.
 */
final class TurnStream {

    private final SessionEventHub sessionEventHub;
    private final TurnTaskMapper turnTaskMapper;
    private final TaskQueue queue;

    TurnStream(SessionEventHub sessionEventHub, TurnTaskMapper turnTaskMapper, TaskQueue queue) {
        this.sessionEventHub = sessionEventHub;
        this.turnTaskMapper = turnTaskMapper;
        this.queue = queue;
    }

    /**
     * The stream of the turn. A sub-agent's turn in the background runs under no turn, and tells
     * its start and end to the turn whose call started it.
     */
    SessionEventTranslator of(Session session, Turn turn) {
        return of(session, turn.id(), turn.parentId(), turn.agent());
    }

    /**
     * The stream of the turn of this id, for whoever writes into it knowing only its id: who runs
     * it and under which turn is read from its task, and not what it asks.
     */
    SessionEventTranslator of(Session session, TurnId turnId) {
        return of(session, turnId, queue.get(turnId.value()).flatMap(turnTaskMapper::callerOf),
                turnTaskMapper.agent(turnId).orElseThrow());
    }

    private SessionEventTranslator of(Session session, TurnId turnId, Optional<TurnId> parentId, AgentDefinition agent) {
        return new SessionEventTranslator(sessionEventHub, session, turnId, parentId, agent,
                turnTaskMapper.withTurnsAbove(turnId), parentId.or(() -> startedBy(turnId)));
    }

    /** The turn whose call started this one in the background; empty for any other turn. */
    private Optional<TurnId> startedBy(TurnId turnId) {
        return queue.get(turnId.value())
                .map(task -> (String) task.payload().get(TurnTaskMapper.STARTED_BY))
                .map(TurnId::of);
    }
}
