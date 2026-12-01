package ai.mindconnect.agent.session.domain;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.StreamEvent;

/**
 * Something that happened in a session, in the one form it has everywhere:
 * on the turn service's channel, in a buffer, on the wire. A kind and the values
 * that belong to it — so an event survives being sent, a plugin's event is
 * no different from the runtime's own, and a client that does not know a
 * kind passes it by.
 *
 * <p>Nobody reads the details by hand: {@link #as} gives one kind in its
 * typed form, {@link #event} every kind the runtime has itself: what the
 * loop reports of a turn ({@code TurnStreamEvent}) and what the runtime adds
 * ({@link SessionStreamEvent}).
 *
 * @param kind         what happened, e.g. {@code token}; a plugin names its
 *                     own with a dot, e.g. {@code review.started}
 * @param sessionId    the session it happened in — a sub-agent's own for
 *                     what a sub-agent does
 * @param turnId       the turn it belongs to; empty when it belongs
 *                     to the session and no turn
 * @param parentTurnId the turn that started this one; empty for a
 *                     turn that was submitted
 * @param details      what belongs to the kind, in values that survive
 *                     being sent: strings, numbers, booleans, lists and maps
 */
public record SessionEvent(String kind, SessionId sessionId, Optional<TurnId> turnId, Optional<TurnId> parentTurnId,
                           Map<String, Object> details) {

    public SessionEvent {
        // Not Map.copyOf: a detail may be absent, and a turn's answer may be empty.
        details = Collections.unmodifiableMap(new LinkedHashMap<>(details));
    }

    /** An event from its typed form: the kind and the values are the ones the form names itself. */
    public static SessionEvent of(SessionId sessionId, Optional<TurnId> turnId, Optional<TurnId> parentTurnId,
                                  StreamEvent event) {
        return new SessionEvent(event.kind(), sessionId, turnId, parentTurnId, event.toDetails());
    }

    /**
     * Whether the event is of this kind. An event kept as {@code error} with the status
     * {@code CANCELLED} — a cancelled turn, as it was told before {@link EventType#CANCELLED} — is of
     * that kind, not {@link EventType#ERROR}.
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
     * The event in its typed form: the way to read it, as a listener of the loop or of management
     * gets its sealed event. One of the runtime's own kinds; {@link SessionStreamEvent.Other} for
     * any other.
     * What comes back is always a {@code TurnStreamEvent} (what the loop reports, an interruption
     * among them) or a {@link SessionStreamEvent} (what the runtime adds, a plugin's event as
     * {@code Other}). Both families are sealed, but they live in two modules and cannot share a
     * sealed root, so a {@code switch} needs these cases:
     *
     * <pre>{@code
     * switch (event.event()) {
     *     case TurnStreamEvent turn -> switch (turn) { ... }          // exhaustive, no default
     *     case SessionStreamEvent session -> switch (session) { ... } // exhaustive, no default
     *     default -> { }                                              // nothing else comes back
     * }
     * }</pre>
     *
     * A plugin's event is read with {@link #as} and the plugin's {@link EventType} constant, e.g.
     * {@code event.as(SkillPlugin.SKILL_LOADED)}.
     */
    public StreamEvent event() {
        for (EventType<?> type : EventType.TYPES) {
            if (is(type)) {
                return type.read(details);
            }
        }
        return new SessionStreamEvent.Other(this);
    }

    /** Whether the event belongs to a turn another turn started — what a sub-agent does. */
    public boolean ofSubAgent() {
        return parentTurnId.isPresent();
    }
}
