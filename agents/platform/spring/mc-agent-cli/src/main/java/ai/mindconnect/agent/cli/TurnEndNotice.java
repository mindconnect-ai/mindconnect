package ai.mindconnect.agent.cli;

import java.util.Optional;

import ai.mindconnect.agent.loop.domain.TurnOutcome;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnStatus;

/**
 * The line that says why a turn ended with nothing, or with less than an answer: without it a turn
 * that ran into a limit looks at the prompt like one the agent never answered.
 */
final class TurnEndNotice {

    private TurnEndNotice() {
    }

    /** The notice for a turn that ended; empty for one that answered within its limits, failed, was cancelled or goes on. */
    static Optional<String> of(Turn turn) {
        Optional<TurnOutcome> outcome = turn.outcome();
        if (turn.status() == TurnStatus.INCOMPLETE) {
            return Optional.of(outcome.flatMap(TurnOutcome::incompleteReason)
                    .map(TurnEndNotice::incomplete)
                    .orElse("The turn ended without an answer."));
        }
        if (turn.status() != TurnStatus.COMPLETED) {
            return Optional.empty();
        }
        Optional<Integer> roundCap = outcome.flatMap(TurnOutcome::roundCap);
        if (roundCap.isPresent()) {
            return Optional.of("The agent reached its limit of " + roundCap.get() + " tool rounds in this turn, so the"
                    + " answer may leave things open. Send \"continue\" to let it go on.");
        }
        return turn.text().isBlank() ? Optional.of("The agent ended the turn without saying anything.")
                : Optional.empty();
    }

    private static String incomplete(TurnOutcome.IncompleteReason reason) {
        return switch (reason) {
            case MAX_ROUNDS -> "The turn ended without an answer: the agent used up its tool rounds and still"
                    + " called tools. Send \"continue\" to let it go on.";
            case MAX_OUTPUT_TOKENS -> "The turn ended without an answer: the model's answer ran into its output"
                    + " limit. Ask for a shorter answer, or raise maxOutputTokens.";
        };
    }
}
