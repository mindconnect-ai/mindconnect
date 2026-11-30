package ai.mindconnect.agent.session.service;

import ai.mindconnect.agent.loop.domain.TurnInterruptionEvent;
import java.util.List;

import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.StreamEvent;
import ai.mindconnect.agent.loop.domain.TurnOutcome;
import ai.mindconnect.agent.loop.domain.TurnStreamEvent;
import ai.mindconnect.agent.loop.service.SubAgentToolResolver;
import ai.mindconnect.agent.session.api.domain.Session;
import ai.mindconnect.agent.session.api.domain.SessionEvent;
import ai.mindconnect.agent.session.api.domain.SessionStreamEvent;
import ai.mindconnect.agent.session.api.domain.Turn;
import ai.mindconnect.agent.session.api.domain.TurnId;

/**
 * Puts one turn on its session's stream: what the agent loop reports of it
 * goes there as it is, and around it what only the turn service knows — that the
 * turn is a sub-agent's, that it stops to ask, how it ended. One object per
 * execution of a turn.
 */
public final class SessionEventTranslator {

    private final SessionEventHub hub;
    private final Session session;
    private final Turn turn;
    /** The turn and the tasks it runs under, nearest first. */
    private final List<TurnId> turns;

    public SessionEventTranslator(SessionEventHub hub, Session session, Turn turn, List<TurnId> turns) {
        this.hub = hub;
        this.session = session;
        this.turn = turn;
        this.turns = List.copyOf(turns);
    }

    /** The turn begins: a turn another turn started is told of as the agent that was called. */
    public void began() {
        if (turn.parent() != null) {
            publish(new SessionStreamEvent.SubAgentStarted(turn.agent().name(),
                    turn.agent().metadata().get(SubAgentToolResolver.ORIGIN) instanceof String origin ? origin : null));
        }
    }

    /**
     * One event of the loop: it is the session's as it is. A steering message the turn took is
     * told as such once it is written, so a client shows it where the model reads it.
     */
    public void report(TurnStreamEvent event) {
        publish(event);
        if (event instanceof TurnStreamEvent.MessageWritten written
                && Boolean.TRUE.equals(written.message().metadata().get(SessionStreamEvent.Steered.STEERING))) {
            publish(new SessionStreamEvent.Steered(written.message().id(), written.message().text()));
        }
    }

    /**
     * The turn came to an outcome: a turn another turn started is told of as the agent that is
     * done. Its own {@code done} is not told here but once the task has recorded the end, by
     * whoever watches the task — so whoever hears it and asks finds the turn ended.
     */
    public void ended(TurnOutcome outcome) {
        if (turn.parent() != null) {
            publish(new SessionStreamEvent.SubAgentDone(turn.agent().name(),
                    outcome.text()));
        }
    }

    /** Something the turn stood still for has been answered: it goes on, though no worker of it is awake yet. */
    public static SessionEvent resumed(Session session, Turn turn) {
        return SessionEvent.of(session.id(), turn.id(), turn.parent(), new SessionStreamEvent.Resumed());
    }

    /**
     * The turn came back with something to ask: one event for each thing it asks that it had not
     * asked when it parked before — a request is told once, however often the turn parks. That it waits
     * is told once the task is parked, by whoever watches the task.
     */
    public void interrupted(List<Interruption> interruptions) {
        for (Interruption asked : interruptions) {
            boolean forCall = asked.call() != null;
            if (Interruption.TOOL_APPROVAL.equals(asked.kind()) && forCall) {
                publish(new TurnInterruptionEvent.ApprovalRequested(asked.id(),
                        asked.call().callId(), asked.call().toolName(), asked.call().arguments(),
                        asked.sessionId(), asked.turnId()));
            } else {
                publish(new TurnInterruptionEvent.InputRequested(asked.id(), asked.kind(),
                        forCall ? asked.call().callId() : null, forCall ? asked.call().toolName() : null,
                        asked.details()));
            }
        }
    }

    /** An approval the turn asked for has its answer, which the turn acts on now: told once for each. */
    public void resolved(Interruption approval, SessionStreamEvent.ApprovalResolved.Resolution resolution) {
        publish(new SessionStreamEvent.ApprovalResolved(approval.id(), approval.call().callId(),
                approval.sessionId(), approval.turnId(), resolution));
    }

    private void publish(StreamEvent event) {
        hub.publish(session, turns, SessionEvent.of(session.id(), turn.id(), turn.parent(), event));
    }
}
