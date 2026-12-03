package ai.mindconnect.agent.session.domain;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.StreamEvent;
import ai.mindconnect.agent.loop.domain.TurnId;

/**
 * A whole step of a turn, in the one form it has everywhere: on the turn service's
 * channel, in a buffer, on the wire. A kind and the values that belong to it — so an
 * event survives being sent, a plugin's event is no different from the runtime's own,
 * and a client that does not know a kind passes it by. The pieces of a message while
 * the model writes it are no events but {@link TurnDelta}s; the message they add up to
 * is one ({@code message}).
 *
 * @param kind         what happened, e.g. {@code tool_call_started}; a plugin names its
 *                     own with a dot, e.g. {@code review.started}
 * @param sessionId    the session it happened in — a sub-agent's own for
 *                     what a sub-agent does
 * @param turnId       the turn it belongs to; empty for what a plugin says
 *                     outside a turn
 * @param parentTurnId the turn that started this one; empty for a
 *                     turn that was submitted
 * @param details      what belongs to the kind, in values that survive
 *                     being sent: strings, numbers, booleans, lists and maps —
 *                     but for the turns a stop event carries ({@link #stopOf})
 */
public record TurnEvent(String kind, SessionId sessionId, Optional<TurnId> turnId, Optional<TurnId> parentTurnId,
                           Map<String, Object> details) {

    /** The detail a stop event carries its turns under, see {@link #stopOf}. */
    private static final String STOPPED_TURNS = "stoppedTurns";

    public TurnEvent {
        // Not Map.copyOf: a detail may be absent, and a turn's answer may be empty.
        details = Collections.unmodifiableMap(new LinkedHashMap<>(details));
    }

    /** An event from its typed form: the kind and the values are the ones the form names itself. */
    public static TurnEvent of(SessionId sessionId, Optional<TurnId> turnId, Optional<TurnId> parentTurnId,
                                  StreamEvent event) {
        return new TurnEvent(event.kind(), sessionId, turnId, parentTurnId, event.toDetails());
    }

    /**
     * Whether the event is of this kind. An event kept as {@code error} with the status
     * {@code CANCELLED} counts as {@link EventType#CANCELLED}, not {@link EventType#FAILED}.
     */
    public boolean is(EventType<?> type) {
        boolean cancelledAsError = EventType.FAILED.kind().equals(kind)
                && TurnStatus.CANCELLED.name().equals(details.get("status"));
        return type.kind().equals(cancelledAsError ? EventType.CANCELLED.kind() : kind);
    }

    /**
     * The event in its typed form; empty when it is of another kind. Meant for a plugin's own events
     * and their {@link EventType} constants; the runtime's own kinds read best with a {@code switch}
     * over {@link #event()}.
     */
    public <T extends StreamEvent> Optional<T> as(EventType<T> type) {
        return is(type) ? Optional.of(type.read(details)) : Optional.empty();
    }

    /**
     * The typed form: a {@code TurnStreamEvent}, a {@link SessionStreamEvent}, or
     * {@link SessionStreamEvent.Other} for a plugin's kind (read that with {@link #as}). The two
     * families live in two modules and share no sealed root, so a {@code switch} needs a
     * {@code default}.
     */
    public StreamEvent event() {
        for (EventType<?> type : EventType.TYPES) {
            if (is(type)) {
                return type.read(details);
            }
        }
        return new SessionStreamEvent.Other(this);
    }

    /** Whether the event is the last of its turn: done, failed or cancelled. */
    public boolean endsTurn() {
        return is(EventType.DONE) || is(EventType.FAILED) || is(EventType.CANCELLED);
    }

    /**
     * This stop event — done, error, cancelled or waiting — with the turns as they stood when it
     * was made: the turn it names and the submitted turn that one runs under. They ride as objects,
     * which do not survive being sent: a stop told on the wire carries none.
     */
    public TurnEvent withStoppedTurns(List<Turn> turns) {
        Map<String, Object> carrying = new LinkedHashMap<>(details);
        carrying.put(STOPPED_TURNS, List.copyOf(turns));
        return new TurnEvent(kind, sessionId, turnId, parentTurnId, carrying);
    }

    /**
     * The turn as it stood when this stop event was made — the turn the event names, or the
     * submitted turn that one runs under; empty for another turn and for any other event. Whoever
     * hears a stop reads from here how the turn stands, never from the turn service afterwards,
     * which may have moved on or, under its retention, forgotten the turn.
     */
    public Optional<Turn> stopOf(TurnId turnId) {
        return stoppedTurns().stream().filter(turn -> turn.id().equals(turnId)).findFirst();
    }

    /** The turns this stop event carries ({@link #withStoppedTurns}); none for any other event. */
    public List<Turn> stoppedTurns() {
        return details.get(STOPPED_TURNS) instanceof List<?> turns
                ? turns.stream().filter(Turn.class::isInstance).map(Turn.class::cast).toList()
                : List.of();
    }

    /** Whether the event belongs to a turn another turn started — what a sub-agent does. */
    public boolean ofSubAgent() {
        return parentTurnId.isPresent();
    }
}
