package ai.mindconnect.agent.loop.domain;

import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * How a whole turn ended — the sum of its rounds. {@link RoundOutcome}s are
 * steps, this is the result. Runtime-owned; the protocol's ResponseStatus is
 * mapped at the API edge.
 *
 * <p>An outcome is not necessarily the end: {@link #waits()} means the turn
 * goes on once what it waits for is there — an answer from a person to what
 * {@link #interruptions()} lists, or a tool that is still running; the caller
 * resumes it then instead of holding a thread.
 *
 * @param incompleteReason why a turn that ended {@link Status#INCOMPLETE} did; empty otherwise
 * @param rounds     how many model rounds were turned; log and task-manager food
 * @param waitingFor the callIds being waited for — only for {@link Status#WAITING}
 * @param interruptions of those, the ones that wait for someone outside — a
 *                   question, an approval — to be answered when the turn is
 *                   resumed; the others wait for a tool to finish
 * @param answer     the final assistant message as the journal stored it — with
 *                   its id, reviewers and advisors applied, every content part
 *                   kept — only for {@link Status#COMPLETED}, empty otherwise;
 *                   the whole message, so that what the model answered beyond
 *                   text reaches the caller as it was stored
 */
public record TurnOutcome(Status status, Optional<IncompleteReason> incompleteReason,
                          Usage usage, int rounds, Set<String> waitingFor, List<Interruption> interruptions,
                          Optional<TurnMessage> answer) {

    public TurnOutcome {
        waitingFor = Set.copyOf(waitingFor);
        interruptions = List.copyOf(interruptions);
    }

    /**
     * How the loop says a turn left. A finished turn keeps it by name (a turn task's state,
     * {@code outcome.status}), so the names stay as they are.
     *
     * <p>{@link #WAITING} covers two cases, which {@link TurnOutcome#waitsForAnswer()} tells apart —
     * the one reader for it on every level: the turn waits for its tools or sub-agents to finish,
     * or for someone to answer what {@link TurnOutcome#interruptions()} lists. The levels above
     * name the two cases each:
     *
     * <ul>
     *   <li>loop outcome → the session's {@code TurnStatus}: {@code COMPLETED}, {@code INCOMPLETE}
     *       and {@code CANCELLED} as they are; {@code WAITING} is {@code WAITING}, or
     *       {@code INTERRUPTED} where it {@linkplain TurnOutcome#waitsForAnswer() waits for an answer};
     *       a turn that threw is {@code FAILED}</li>
     *   <li>{@code TurnStatus} → {@code SessionStatus}, over a session and every session beneath it:
     *       anything that runs, stands in line or waits for its tools is {@code BUSY}; else an open
     *       interruption is {@code NEEDS_ANSWER}; else {@code IDLE}</li>
     *   <li>{@code SessionStatus} → management's {@code ManagedSession.Status}: {@code IDLE} and
     *       {@code BUSY} as they are, except that an open interruption anywhere in the tree is
     *       {@code NEEDS_APPROVAL} (a tool approval) or {@code NEEDS_INPUT} (any other question),
     *       also while something else in the tree is busy</li>
     * </ul>
     */
    public enum Status { COMPLETED, INCOMPLETE, CANCELLED, WAITING }

    public enum IncompleteReason { MAX_ROUNDS, MAX_OUTPUT_TOKENS }

    public static TurnOutcome completed(Usage usage, int rounds, TurnMessage answer) {
        return new TurnOutcome(Status.COMPLETED, Optional.empty(), usage, rounds, Set.of(), List.of(), Optional.of(answer));
    }

    public static TurnOutcome incomplete(IncompleteReason reason, Usage usage, int rounds) {
        return new TurnOutcome(Status.INCOMPLETE, Optional.of(reason), usage, rounds, Set.of(), List.of(), Optional.empty());
    }

    public static TurnOutcome cancelled(Usage usage, int rounds) {
        return new TurnOutcome(Status.CANCELLED, Optional.empty(), usage, rounds, Set.of(), List.of(), Optional.empty());
    }

    /** Not the end — the turn resumes when these calls are done. */
    public static TurnOutcome waiting(Set<String> callIds, List<Interruption> interruptions, Usage usage, int rounds) {
        return new TurnOutcome(Status.WAITING, Optional.empty(), usage, rounds, callIds, interruptions, Optional.empty());
    }

    /** The answer's text, empty when the turn did not complete; the whole message is {@link #answer()}. */
    public String text() {
        return answer.map(TurnMessage::text).orElse("");
    }

    public boolean waits() {
        return status == Status.WAITING;
    }

    /**
     * Whether the turn waits for someone to answer what {@link #interruptions()} lists — a person,
     * not a tool. The one reader for this case, here as on {@code Turn}: see {@link Status}.
     */
    public boolean waitsForAnswer() {
        return waits() && !interruptions.isEmpty();
    }

    @Override
    public String toString() {
        if (waits()) {
            return "WAITING on " + waitingFor + " after " + rounds + " round(s)";
        }
        return status.name() + incompleteReason.map(reason -> ":" + reason.name()).orElse("")
                + " after " + rounds + " round(s)";
    }
}
