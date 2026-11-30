package ai.mindconnect.agent.command;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.Usage;
import ai.mindconnect.agent.management.api.domain.ManagedSession;
import ai.mindconnect.agent.session.api.domain.Turn;
import ai.mindconnect.agent.session.api.domain.TurnStatus;

/**
 * How a turn of {@code mc ask} or {@code mc resume} stands when the call returns: ended, or waiting
 * for what {@link #interruptions} lists. The status names are the session's where it waits
 * ({@code needs_approval}, {@code needs_input}) and the turn's where it ended ({@code failed},
 * {@code cancelled}); a turn that ended with an answer is {@code done}.
 *
 * @param text  the answer; {@code null} while the turn has none
 * @param error why the turn failed or ended without an answer; {@code null} otherwise
 */
record TurnResult(String sessionId, String turnId, String status, String text, List<OpenInterruption> interruptions,
                  Usage usage, String error) {

    static final String DONE = "done";

    static TurnResult of(Turn turn) {
        String text = turn.outcome() == null || turn.outcome().text().isEmpty() ? null : turn.outcome().text();
        Usage usage = turn.outcome() == null ? Usage.ZERO : turn.outcome().usage();
        return new TurnResult(turn.sessionId().value(), turn.id().value(), status(turn), text,
                turn.interruptions().stream().map(OpenInterruption::of).toList(), usage, error(turn));
    }

    ExitCode exitCode() {
        if (DONE.equals(status)) {
            return ExitCode.DONE;
        }
        return interruptions.isEmpty() ? ExitCode.FAILED : ExitCode.WAITING;
    }

    /** The result of the call; {@code streamed} when the answer is on stdout already. */
    CommandResult result(boolean streamed) {
        List<String> lines = new ArrayList<>();
        if (streamed) {
            // Ends the line the answer stands on.
            lines.add("");
        } else if (text != null) {
            lines.add(text);
        }
        lines.add("status: " + status);
        lines.add("session: " + sessionId + "  turn: " + turnId);
        interruptions.forEach(interruption -> lines.add(interruption.line()));
        lines.add("usage: " + usage.inputTokens() + " input, " + usage.outputTokens() + " output tokens");
        if (error != null) {
            lines.add("error: " + error);
        }
        return new CommandResult(exitCode(), String.join(System.lineSeparator(), lines), this);
    }

    private static String status(Turn turn) {
        if (turn.waitsForAnswer()) {
            boolean approval = turn.interruptions().stream()
                    .anyMatch(interruption -> Interruption.TOOL_APPROVAL.equals(interruption.kind()));
            return name(approval ? ManagedSession.Status.NEEDS_APPROVAL : ManagedSession.Status.NEEDS_INPUT);
        }
        return switch (turn.status()) {
            case COMPLETED -> DONE;
            case CANCELLED -> name(TurnStatus.CANCELLED);
            default -> name(TurnStatus.FAILED);
        };
    }

    private static String error(Turn turn) {
        if (turn.status() == TurnStatus.INCOMPLETE) {
            return "The turn ended without an answer: " + turn.outcome().incompleteReason();
        }
        return turn.error();
    }

    private static String name(Enum<?> status) {
        return status.name().toLowerCase(Locale.ROOT);
    }
}
