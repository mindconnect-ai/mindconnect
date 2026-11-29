package ai.mindconnect.agent.loop.domain;

import java.util.List;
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
 * @param rounds     how many model rounds were turned; log and task-manager food
 * @param waitingFor the callIds being waited for — only for {@link Status#WAITING}
 * @param interruptions of those, the ones that wait for someone outside — a
 *                   question, an approval — to be answered when the turn is
 *                   resumed; the others wait for a tool to finish
 * @param text       the final answer as persisted (reviewers applied) — only
 *                   for {@link Status#COMPLETED}, empty otherwise
 */
public record TurnOutcome(Status status, IncompleteReason incompleteReason,
                          Usage usage, int rounds, Set<String> waitingFor, List<Interruption> interruptions,
                          String text) {

    public TurnOutcome {
        waitingFor = Set.copyOf(waitingFor);
        interruptions = List.copyOf(interruptions);
    }

    public enum Status { COMPLETED, INCOMPLETE, CANCELLED, WAITING }

    public enum IncompleteReason { MAX_ROUNDS, MAX_OUTPUT_TOKENS }

    public static TurnOutcome completed(Usage usage, int rounds, String text) {
        return new TurnOutcome(Status.COMPLETED, null, usage, rounds, Set.of(), List.of(), text);
    }

    public static TurnOutcome incomplete(IncompleteReason reason, Usage usage, int rounds) {
        return new TurnOutcome(Status.INCOMPLETE, reason, usage, rounds, Set.of(), List.of(), "");
    }

    public static TurnOutcome cancelled(Usage usage, int rounds) {
        return new TurnOutcome(Status.CANCELLED, null, usage, rounds, Set.of(), List.of(), "");
    }

    /** Not the end — the turn resumes when these calls are done. */
    public static TurnOutcome waiting(Set<String> callIds, List<Interruption> interruptions, Usage usage, int rounds) {
        return new TurnOutcome(Status.WAITING, null, usage, rounds, callIds, interruptions, "");
    }

    public boolean waits() {
        return status == Status.WAITING;
    }

    /** Whether the turn waits for someone to answer what {@link #interruptions()} lists — a person, not a tool. */
    public boolean waitsForAnswer() {
        return waits() && !interruptions.isEmpty();
    }

    @Override
    public String toString() {
        if (waits()) {
            return "WAITING on " + waitingFor + " after " + rounds + " round(s)";
        }
        return incompleteReason == null
                ? status.name() + " after " + rounds + " round(s)"
                : status.name() + ":" + incompleteReason.name() + " after " + rounds + " round(s)";
    }
}
