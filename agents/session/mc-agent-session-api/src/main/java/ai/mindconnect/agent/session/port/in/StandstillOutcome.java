package ai.mindconnect.agent.session.port.in;

import java.util.stream.Collectors;

import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.TurnOutcome;
import ai.mindconnect.agent.loop.domain.TurnProgress;
import ai.mindconnect.agent.loop.domain.Usage;
import ai.mindconnect.agent.session.domain.Turn;

/** The outcome of a turn that stands still without having completed, as {@link SessionRuntime#ask} throws it. */
final class StandstillOutcome {

    private StandstillOutcome() {
    }

    /**
     * A waiting turn's outcome names what it asks, also where the runtime has recorded none yet — a
     * parked turn keeps no outcome, so its rounds and usage are counted from what it wrote; a turn
     * cancelled while its model was asked has recorded none either.
     */
    static TurnOutcome of(Turn turn, TurnService turnService) {
        if (!turn.waitsForAnswer()) {
            return turn.outcome().orElseGet(() -> TurnOutcome.cancelled(Usage.ZERO, 0));
        }
        TurnProgress soFar = TurnProgress.of(turnService.messages(turn.id()));
        return TurnOutcome.waiting(
                turn.interruptions().stream().map(Interruption::id).collect(Collectors.toUnmodifiableSet()),
                turn.interruptions(), soFar.usage(), soFar.modelRounds());
    }
}
