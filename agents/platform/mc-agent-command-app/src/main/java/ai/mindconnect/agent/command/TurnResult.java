package ai.mindconnect.agent.command;

import java.util.ArrayList;
import java.util.List;

import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.Usage;
import ai.mindconnect.agent.session.api.domain.SessionStatus;
import ai.mindconnect.agent.session.api.domain.TurnId;

/**
 * How the session stands when {@code mc ask} or {@code mc resume} returns, and the session's turns
 * that ran in the call — the one the call started or answered, then those the work it left running
 * started, such as the turn a background sub-agent's report opens. The fields beside {@link #turns}
 * speak for the whole call: the status is the session tree's — {@code needs_approval} or
 * {@code needs_input} while anything in it waits, {@code busy} when it still works as the wait limit
 * passes — else the last turn's.
 *
 * @param turnId        the turn the call started or answered; else the first of the turns, {@code null}
 *                      when no turn of the session ran
 * @param text          the last turn's answer; {@code null} while it has none
 * @param interruptions what waits for an answer anywhere in the session tree
 * @param usage         what the turns' model calls cost, together; {@code null} when no turn of the session
 *                      ran in the call (a sub-agent's calls are counted in its own session)
 * @param error         why the last turn failed or ended without an answer; {@code null} otherwise
 * @param errorKind     what kind of failure the last turn's was ({@link TurnSummary#errorKind()});
 *                      {@code null} when it did not fail
 */
record TurnResult(String sessionId, String turnId, String status, String text, List<OpenInterruption> interruptions,
                  Usage usage, String error, String errorKind, List<TurnSummary> turns) {

    /**
     * @param followed the turn the call started or answered; {@code null} for none of the session's own
     * @param open     what waits for an answer in the session tree now
     */
    static TurnResult of(String sessionId, String followed, List<TurnSummary> turns, SessionStatus rest,
                         List<Interruption> open) {
        TurnSummary last = turns.isEmpty() ? null : turns.getLast();
        String status = switch (rest) {
            case NEEDS_ANSWER -> TurnSummary.waitingFor(open);
            case BUSY -> TurnSummary.BUSY;
            case IDLE -> last == null ? TurnSummary.DONE : last.status();
        };
        String turnId = followed != null || turns.isEmpty() ? followed : turns.getFirst().turnId();
        return new TurnResult(sessionId, turnId, status,
                last == null ? null : last.text(), open.stream().map(OpenInterruption::of).toList(),
                turns.isEmpty() ? null : turns.stream().map(TurnSummary::usage).reduce(Usage.ZERO, Usage::plus),
                last == null ? null : last.error(), last == null ? null : last.errorKind(), turns);
    }

    ExitCode exitCode() {
        if (TurnSummary.DONE.equals(status)) {
            return ExitCode.DONE;
        }
        if (TurnSummary.BUSY.equals(status)) {
            return ExitCode.BUSY;
        }
        return TurnSummary.NEEDS_APPROVAL.equals(status) || TurnSummary.NEEDS_INPUT.equals(status)
                ? ExitCode.WAITING : ExitCode.FAILED;
    }

    /** The result of the call; what {@code stream} printed of the answers already is not printed again. */
    CommandResult result(TextStream stream) {
        List<String> lines = new ArrayList<>();
        if (stream.streamedAny()) {
            // Ends the line the answer stands on.
            lines.add("");
        }
        turns.stream().filter(turn -> turn.text() != null && !stream.streamed(TurnId.of(turn.turnId())))
                .forEach(turn -> lines.add(turn.text()));
        lines.add("status: " + status);
        lines.add("session: " + sessionId + (turnId == null ? "" : "  turn: " + turnId));
        if (turns.size() > 1) {
            turns.forEach(turn -> lines.add("turn " + turn.turnId() + ": " + turn.status()));
        }
        interruptions.forEach(interruption -> lines.add(interruption.line()));
        if (usage != null) {
            lines.add("usage: " + usage.inputTokens() + " input, " + usage.outputTokens() + " output tokens");
        }
        if (error != null) {
            lines.add("error: " + error);
        }
        if (errorKind != null) {
            lines.add("error kind: " + errorKind);
        }
        return new CommandResult(exitCode(), String.join(System.lineSeparator(), lines), this);
    }
}
