package ai.mindconnect.agent.session.taskqueue.service;

import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.port.out.SessionCleanup;
import ai.mindconnect.taskqueue.TaskQueue;

/**
 * What the queue keeps of a session that is deleted: its unfinished turns are cancelled, with the
 * tool calls and sub-agents under them, and its line of turns is forgotten. A turn that waits for an
 * approval without a time limit would otherwise wait for good, holding its records and the line's
 * entries. The turns are cancelled on the queue alone: the session's messages are gone already, and
 * closing the open calls of a turn would write into a session that no longer exists.
 */
final class SessionTurnCleanup implements SessionCleanup {

    private final TaskQueue queue;
    private final TurnTaskMapper turnTaskMapper;
    private final SessionTurnOrder order;

    SessionTurnCleanup(TaskQueue queue, TurnTaskMapper turnTaskMapper, SessionTurnOrder order) {
        this.queue = queue;
        this.turnTaskMapper = turnTaskMapper;
        this.order = order;
    }

    @Override
    public void deleted(Session session) {
        for (Turn turn : turnTaskMapper.unfinishedTurns(session.id())) {
            queue.cancel(turn.id().value());
        }
        order.clear(session.id());
    }
}
