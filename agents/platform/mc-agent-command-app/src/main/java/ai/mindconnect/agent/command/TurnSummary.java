package ai.mindconnect.agent.command;

import java.util.List;
import java.util.Locale;

import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.TurnFailure;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.TurnOutcome;
import ai.mindconnect.agent.loop.domain.TurnProgress;
import ai.mindconnect.agent.loop.domain.Usage;
import ai.mindconnect.agent.management.api.domain.ManagedSession;
import ai.mindconnect.agent.session.api.domain.Turn;
import ai.mindconnect.agent.session.api.domain.TurnStatus;

/**
 * One turn of the session as {@code mc ask} and {@code mc resume} report it. The status names are
 * the session's where it waits ({@code needs_approval}, {@code needs_input}) or still works
 * ({@code busy}), and the turn's where it ended ({@code failed}, {@code cancelled}); a turn that
 * ended with an answer is {@code done}.
 *
 * @param text  the answer; {@code null} while the turn has none
 * @param usage what the turn's model calls cost so far, counted from its messages, which carry it
 *              also while the turn waits
 * @param error     why the turn failed or ended without an answer; {@code null} otherwise
 * @param errorKind what kind of failure it was, the {@link TurnFailure.Kind} in lower case
 *                  ({@code rate_limited}, {@code model_unavailable}, {@code model_not_configured},
 *                  {@code other}); {@code null} for a turn that did not fail
 */
record TurnSummary(String turnId, String status, String text, Usage usage, String error, String errorKind) {

    static final String DONE = "done";
    static final String BUSY = name(ManagedSession.Status.BUSY);
    static final String NEEDS_APPROVAL = name(ManagedSession.Status.NEEDS_APPROVAL);
    static final String NEEDS_INPUT = name(ManagedSession.Status.NEEDS_INPUT);

    /** @param messages what the turn has written into its session */
    static TurnSummary of(Turn turn, List<TurnMessage> messages) {
        String text = turn.outcome().map(TurnOutcome::text).filter(answer -> !answer.isEmpty()).orElse(null);
        return new TurnSummary(turn.id().value(), status(turn), text, TurnProgress.of(messages).usage(), error(turn),
                turn.failure().map(failure -> name(failure.kind())).orElse(null));
    }

    /** {@code needs_approval} when one of them is an approval, else {@code needs_input}. */
    static String waitingFor(List<Interruption> interruptions) {
        return interruptions.stream().anyMatch(interruption -> interruption.toolApproval().isPresent())
                ? NEEDS_APPROVAL : NEEDS_INPUT;
    }

    private static String status(Turn turn) {
        if (turn.waitsForAnswer()) {
            return waitingFor(turn.interruptions());
        }
        return switch (turn.status()) {
            case COMPLETED -> DONE;
            case CANCELLED -> name(TurnStatus.CANCELLED);
            case INCOMPLETE, FAILED -> name(TurnStatus.FAILED);
            default -> BUSY;
        };
    }

    private static String error(Turn turn) {
        if (turn.status() == TurnStatus.INCOMPLETE) {
            return "The turn ended without an answer: "
                    + turn.outcome().flatMap(TurnOutcome::incompleteReason).map(Enum::name).orElse(null);
        }
        return turn.failure().map(TurnFailure::message).orElse(null);
    }

    private static String name(Enum<?> status) {
        return status.name().toLowerCase(Locale.ROOT);
    }
}
