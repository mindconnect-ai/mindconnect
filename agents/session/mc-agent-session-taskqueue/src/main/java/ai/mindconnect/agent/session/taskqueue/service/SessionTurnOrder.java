package ai.mindconnect.agent.session.taskqueue.service;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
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
 *
 * <p>The line starts at the turn that began last: once a turn begins, every turn before it has
 * ended, and nobody reads the chain that led to it again, so it goes. What a line keeps is the
 * turn underway and those that stand behind it.
 */
final class SessionTurnOrder {

    private static final String FIRST = "first";
    /** Where lines written before they were cut kept a hint of their end; read until the line is first cut. */
    private static final String LAST = "last";
    private static final String AFTER = "after:";
    /** The turn of the line that began to run last: every turn before it had ended by then. */
    private static final String BEGUN = "begun";
    /**
     * Where the line starts: the turn that began last, set before the chain that led to it goes. A walk
     * along the line that finds the start moved meanwhile may have run into a cut, and walks again.
     */
    private static final String HEAD = "head";

    private final SharedStateStore state;
    private final ScopeSupplier scope;

    /** @param scope whose namespace a session's line is kept in: the one current when it is asked */
    SessionTurnOrder(SharedStateStore state, ScopeSupplier scope) {
        this.state = state;
        this.scope = scope;
    }

    /** The turn at the end of the session's line; empty when no turn was ever submitted to it. */
    Optional<TurnId> last(SessionId sessionId) {
        List<String> line = walk(lineOf(sessionId));
        return line.isEmpty() ? Optional.empty() : Optional.of(TurnId.of(line.getLast()));
    }

    /** Lines the turn up in its session; the turn it has to wait for, empty when it is the session's first. */
    Optional<TurnId> enqueue(SessionId sessionId, TurnId turnId) {
        String line = lineOf(sessionId);
        while (true) {
            Optional<Object> head = state.get(line, HEAD);
            List<String> turns = walk(line);
            String previous = turns.isEmpty() ? FIRST : turns.getLast();
            boolean claimed;
            while (!(claimed = state.putIfAbsent(line, AFTER + previous, turnId.value()))) {
                Optional<Object> next = state.get(line, AFTER + previous);
                if (next.isEmpty()) {
                    break;                          // cut away meanwhile: from the start again
                }
                previous = String.valueOf(next.get());
            }
            // A place claimed behind a turn the line was cut before is no place in the line.
            if (claimed && (state.get(line, HEAD).equals(head) || walk(line).contains(turnId.value()))) {
                return FIRST.equals(previous) ? Optional.empty() : Optional.of(TurnId.of(previous));
            }
            if (claimed) {
                state.remove(line, AFTER + previous);
            }
        }
    }

    /**
     * Notes that the turn has begun to run, which it does only once every turn before it has ended,
     * and cuts the line before it.
     */
    void began(SessionId sessionId, TurnId turnId) {
        String line = lineOf(sessionId);
        state.put(line, BEGUN, turnId.value());
        state.put(line, HEAD, turnId.value());
        Map<String, List<String>> placesBehind = new HashMap<>();
        state.all(line).forEach((key, value) -> {
            if (key.startsWith(AFTER)) {
                placesBehind.computeIfAbsent(String.valueOf(value), turn -> new ArrayList<>()).add(key);
            }
        });
        Deque<String> reached = new ArrayDeque<>(List.of(turnId.value()));
        while (!reached.isEmpty()) {
            for (String place : placesBehind.getOrDefault(reached.pop(), List.of())) {
                state.remove(line, place);
                reached.push(place.substring(AFTER.length()));
            }
        }
        state.remove(line, LAST);
    }

    /**
     * The turn of the line that began to run last; empty in a line that notes none. A turn behind it in the line that is gone from the queue never ran: it was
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

    /**
     * The turns of the line from its start to its end. Walked again when the start moved meanwhile:
     * the line may have been cut under the walk.
     */
    private List<String> walk(String line) {
        while (true) {
            Optional<Object> head = state.get(line, HEAD);
            List<String> turns = new ArrayList<>();
            String at = head.or(() -> state.get(line, LAST)).map(String::valueOf).orElse(FIRST);
            if (!FIRST.equals(at)) {
                turns.add(at);
            }
            Optional<Object> next;
            while ((next = state.get(line, AFTER + at)).isPresent()) {
                at = String.valueOf(next.get());
                turns.add(at);
            }
            if (state.get(line, HEAD).equals(head)) {
                return turns;
            }
        }
    }

    private String lineOf(SessionId sessionId) {
        return "session-turns:" + scope.namespace().value() + ":" + sessionId.value();
    }
}
