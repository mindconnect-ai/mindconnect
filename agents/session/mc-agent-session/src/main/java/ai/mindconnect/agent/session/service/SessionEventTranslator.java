package ai.mindconnect.agent.session.service;

import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnInterruptionEvent;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.StreamEvent;
import ai.mindconnect.agent.loop.domain.TurnFailure;
import ai.mindconnect.agent.loop.domain.TurnOutcome;
import ai.mindconnect.agent.loop.domain.TurnStreamEvent;
import ai.mindconnect.agent.loop.service.SubAgentToolResolver;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionStreamEvent;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnDelta;
import ai.mindconnect.agent.session.domain.TurnEvent;

/**
 * Puts one turn on its session's stream: what the agent loop reports of it
 * goes there — the pieces of a message as {@link TurnDelta}s, every whole step as a
 * {@link TurnEvent} — and around it what only the turn service knows — that the
 * turn is a sub-agent's, that a call of it asks, how it ended. One object for
 * whoever tells of the turn: each execution of it, and whoever writes into its
 * session from outside.
 */
public final class SessionEventTranslator {

    private final SessionEventHub hub;
    private final Session session;
    private final TurnId turnId;
    /** The turn this one runs under as a sub-agent; empty for a turn of its own. */
    private final Optional<TurnId> parentId;
    /** The agent the turn runs. */
    private final AgentDefinition agent;
    /** The turn and the tasks it runs under, nearest first. */
    private final List<TurnId> turns;
    /** The turn that started this one as a sub-agent; empty for a turn nobody else started. */
    private final Optional<TurnId> caller;

    /**
     * @param parentId the turn this one runs under as a sub-agent ({@link Turn#parentId()})
     * @param turns    the turn and the tasks it runs under, nearest first
     * @param caller   the turn that started this one as a sub-agent: its parent, or for a sub-agent
     *                 working in the background the turn whose call started it, which is no parent
     */
    public SessionEventTranslator(SessionEventHub hub, Session session, TurnId turnId, Optional<TurnId> parentId,
                                  AgentDefinition agent, List<TurnId> turns, Optional<TurnId> caller) {
        this.hub = hub;
        this.session = session;
        this.turnId = turnId;
        this.parentId = parentId;
        this.agent = agent;
        this.turns = List.copyOf(turns);
        this.caller = caller;
    }

    /** The turn begins: a turn another turn started is told of as the agent that was called. */
    public void began() {
        if (caller.isPresent()) {
            publishForCaller(new SessionStreamEvent.SubAgentStarted(agent.name(),
                    Optional.ofNullable(agent.metadata().get(SubAgentToolResolver.ORIGIN) instanceof String origin
                            ? origin : null)));
        }
    }

    /**
     * One event of the loop: a piece of text or of thinking is told as a piece, anything else is
     * the session's as it is. A steering message the turn took is told as such once it is written,
     * so a client shows it where the model reads it.
     */
    public void report(TurnStreamEvent event) {
        switch (event) {
            case TurnStreamEvent.TextDelta piece -> publish(TurnDelta.Kind.TEXT, piece.text());
            case TurnStreamEvent.Thinking piece -> publish(TurnDelta.Kind.THINKING, piece.text());
            default -> publish(event);
        }
        if (event instanceof TurnStreamEvent.MessageWritten written
                && Boolean.TRUE.equals(written.message().metadata().get(SessionStreamEvent.Steered.STEERING))) {
            publish(new SessionStreamEvent.Steered(written.message().id(), written.message().text()));
        }
    }

    /**
     * The turn ended, however it did: a turn another turn started is told of as the agent that is
     * done, with how it ended and, when it broke off, why. Its own {@code done} is not told here but
     * once the task has recorded the end, by whoever watches the task — so whoever hears it and asks
     * finds the turn ended.
     */
    public void ended(Turn ended) {
        if (caller.isPresent()) {
            publishForCaller(new SessionStreamEvent.SubAgentDone(agent.name(), ended.status(),
                    ended.outcome().map(TurnOutcome::text).orElse(null),
                    ended.failure().map(TurnFailure::message).orElse(null)));
        }
    }

    /** Something the turn waited for has been answered, told for each answer: it goes on, though no worker of it is awake yet. */
    public void resumed() {
        publish(new SessionStreamEvent.Resumed());
    }

    /**
     * A call of the turn has something to ask: told once, when the question is written. That the
     * turn waits is told once the call's task is parked, by whoever watches the task.
     */
    public void interrupted(Interruption asked) {
        if (Interruption.TOOL_APPROVAL.equals(asked.kind())) {
            publish(new TurnInterruptionEvent.ApprovalRequested(asked.id(), asked.call().toolName(),
                    asked.runsWith(), asked.sessionId(), asked.turnId(), asked.approvableForSession()));
        } else {
            publish(new TurnInterruptionEvent.InputRequested(asked.id(), asked.kind(),
                    asked.call().toolName(), asked.details()));
        }
    }

    /** An approval a call of the turn asked for has its answer, which the call acts on now: told once for each. */
    public void resolved(String callId, SessionStreamEvent.ApprovalResolved.Resolution resolution) {
        publish(new SessionStreamEvent.ApprovalResolved(callId, session.id(), turnId, resolution));
    }

    private void publish(StreamEvent event) {
        hub.publish(session, turns, TurnEvent.of(session.id(), Optional.of(turnId), parentId, event));
    }

    private void publish(TurnDelta.Kind kind, String text) {
        hub.publish(session, turns, new TurnDelta(kind, session.id(), turnId, parentId, text));
    }

    /**
     * A sub-agent's start or end, for the turns above it and for its caller: a sub-agent working in the
     * background runs under no task of its caller's, yet whoever follows the caller hears of it, and a
     * replayed stream shows it under the caller's turn as a called agent's.
     */
    private void publishForCaller(StreamEvent event) {
        List<TurnId> heardBy = turns.contains(caller.orElseThrow()) ? turns
                : Stream.concat(turns.stream(), caller.stream()).toList();
        hub.publish(session, heardBy, TurnEvent.of(session.id(), Optional.of(turnId), caller, event));
    }
}
