package ai.mindconnect.agent.session.taskqueue.service;

import java.util.Optional;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.session.domain.TurnId;
import ai.mindconnect.taskqueue.SharedStateStore;

/**
 * Puts the turns of one session in a line. Two turns that ran in a session
 * at once would write into each other's conversation — a question between
 * another turn's tool call and its result — so each turn is told which one
 * it comes after, and waits for that one to end.
 *
 * <p>The line is a chain in the shared state: every turn claims the place
 * behind another with a put-if-absent, which only one can win. That makes
 * it hold across processes without a lock — whoever loses the place walks
 * on to the turn that took it.
 */
final class SessionTurnOrder {

    private static final String FIRST = "first";
    private static final String LAST = "last";
    private static final String AFTER = "after:";
    /** The turn of the line that began to run last: every turn before it had ended by then. */
    private static final String BEGUN = "begun";

    private final SharedStateStore state;
    private final ScopeSupplier scope;

    /** @param scope whose namespace a session's line is kept in: the one current when it is asked */
    SessionTurnOrder(SharedStateStore state, ScopeSupplier scope) {
        this.state = state;
        this.scope = scope;
    }

    /** The turn at the end of the session's line; empty when no turn was ever submitted to it. */
    Optional<TurnId> last(SessionId sessionId) {
        String line = lineOf(sessionId);
        Optional<String> last = state.get(line, LAST).map(String::valueOf);
        // The hint may lag behind: on along the chain to its end.
        Optional<String> next = last;
        while (next.isPresent()) {
            last = next;
            next = state.get(line, AFTER + last.get()).map(String::valueOf);
        }
        return last.map(TurnId::of);
    }

    /** Lines the turn up in its session; the turn it has to wait for, empty when it is the session's first. */
    Optional<TurnId> enqueue(SessionId sessionId, TurnId turnId) {
        String line = lineOf(sessionId);
        // LAST is only a hint where the end is — it may lag behind, which
        // costs a few steps along the chain and never a wrong place.
        String previous = state.get(line, LAST).map(String::valueOf).orElse(FIRST);
        while (!state.putIfAbsent(line, AFTER + previous, turnId.value())) {
            previous = String.valueOf(state.get(line, AFTER + previous).orElseThrow());
        }
        state.put(line, LAST, turnId.value());
        return FIRST.equals(previous) ? Optional.empty() : Optional.of(TurnId.of(previous));
    }

    /** Notes that the turn has begun to run, which it does only once every turn before it has ended. */
    void began(SessionId sessionId, TurnId turnId) {
        state.put(lineOf(sessionId), BEGUN, turnId.value());
    }

    /**
     * The turn of the line that began to run last; empty in a line where none has, or one kept before
     * this was noted. A turn behind it in the line that is gone from the queue never ran: it was
     * withdrawn while it stood in line, and the turns before it may still be unfinished.
     */
    Optional<TurnId> lastBegun(SessionId sessionId) {
        return state.get(lineOf(sessionId), BEGUN).map(String::valueOf).map(TurnId::of);
    }

    /**
     * The turn lined up right before {@code turnId}, read from the line itself, for a turn whose task
     * the queue has forgotten; empty for the first turn of the line.
     */
    Optional<TurnId> before(SessionId sessionId, TurnId turnId) {
        return state.all(lineOf(sessionId)).entrySet().stream()
                .filter(entry -> entry.getKey().startsWith(AFTER) && turnId.value().equals(String.valueOf(entry.getValue())))
                .map(entry -> entry.getKey().substring(AFTER.length()))
                .filter(previous -> !FIRST.equals(previous))
                .map(TurnId::of)
                .findFirst();
    }

    /** Forgets the session's line, for a session that is gone; how many entries it had. */
    int clear(SessionId sessionId) {
        return state.clear(lineOf(sessionId));
    }

    private String lineOf(SessionId sessionId) {
        return "session-turns:" + scope.namespace().value() + ":" + sessionId.value();
    }
}
