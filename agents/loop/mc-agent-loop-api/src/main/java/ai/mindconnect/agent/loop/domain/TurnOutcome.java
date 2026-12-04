package ai.mindconnect.agent.loop.domain;

import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * How a whole turn ended — the sum of its rounds. {@link RoundOutcome}s are
 * steps, this is the result.
 *
 * <p>An outcome is not necessarily the end: {@link #waits()} means the turn
 * goes on once what it waits for is there — an answer from a person to what
 * {@link #interruptions()} lists, or a tool that is still running; the caller
 * resumes it then instead of holding a thread.
 *
 * @param incompleteReason why a turn that ended {@link Status#INCOMPLETE} did; empty otherwise —
 *                   {@code MAX_ROUNDS} only when the model called tools even in the last call, which
 *                   allowed none; a turn that reaches its round cap otherwise completes ({@link #roundCap()})
 * @param rounds     how many model rounds were turned; log and task-manager food
 * @param waitingFor the callIds being waited for — only for {@link Status#WAITING} and {@link Status#INTERRUPTED}
 * @param interruptions of those, the ones that wait for someone outside — a
 *                   question, an approval — to be answered when the turn is
 *                   resumed: the open questions among the turn's messages
 *                   ({@link TurnHistory#openInterruptions}); the others wait
 *                   for a tool to finish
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
     * How the loop says a turn left; a finished turn keeps it by name, so the names stay as they are.
     * {@link #WAITING} waits for its tools, {@link #INTERRUPTED} for someone to answer what
     * {@link TurnOutcome#interruptions()} lists. A session's turn uses the same words for where it
     * stands, read from its calls and not from this outcome: there {@code INTERRUPTED} holds once
     * nothing of the turn works any more and a call of it asks.
     */
    public enum Status { COMPLETED, INCOMPLETE, CANCELLED, WAITING, INTERRUPTED }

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

    /** Not the end — the turn resumes when these calls are done; interrupted when one of them asks someone. */
    public static TurnOutcome waiting(Set<String> callIds, List<Interruption> interruptions, Usage usage, int rounds) {
        return new TurnOutcome(interruptions.isEmpty() ? Status.WAITING : Status.INTERRUPTED, Optional.empty(), usage,
                rounds, callIds, interruptions, Optional.empty());
    }

    /**
     * The round cap a completed turn reached: it answered in a last model call that could call no
     * tool, so the answer may leave things open. Empty for a turn that answered before.
     */
    public Optional<Integer> roundCap() {
        return answer.flatMap(TurnMessage::roundCap);
    }

    /** The answer's text, empty when the turn did not complete; the whole message is {@link #answer()}. */
    public String text() {
        return answer.map(TurnMessage::text).orElse("");
    }

    public boolean waits() {
        return status == Status.WAITING || status == Status.INTERRUPTED;
    }

    /**
     * Whether the turn waits for someone to answer what {@link #interruptions()} lists — a person,
     * not a tool.
     */
    public boolean waitsForAnswer() {
        return status == Status.INTERRUPTED;
    }

    @Override
    public String toString() {
        if (waits()) {
            return status.name() + " on " + waitingFor + " after " + rounds + " round(s)";
        }
        return status.name() + incompleteReason.map(reason -> ":" + reason.name()).orElse("")
                + roundCap().map(cap -> " at the round cap of " + cap).orElse("")
                + " after " + rounds + " round(s)";
    }
}
