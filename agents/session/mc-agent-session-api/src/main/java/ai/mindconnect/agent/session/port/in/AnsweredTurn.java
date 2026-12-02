package ai.mindconnect.agent.session.port.in;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.ContentPart;
import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.TurnFailedException;
import ai.mindconnect.agent.loop.domain.TurnHistory;
import ai.mindconnect.agent.loop.domain.TurnNotCompletedException;
import ai.mindconnect.agent.loop.domain.TurnOutcome;
import ai.mindconnect.agent.loop.domain.TurnProgress;
import ai.mindconnect.agent.loop.domain.Usage;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnRequest;
import ai.mindconnect.agent.session.domain.TurnStatus;
import ai.mindconnect.schema.TypeSchema;

/** A turn {@link SessionRuntime#ask} waited for, known to have ended with an answer, which it reads as text or as a value. */
final class AnsweredTurn {

    private final TurnService turnService;
    private final Turn turn;

    private AnsweredTurn(TurnService turnService, Turn turn) {
        this.turnService = turnService;
        this.turn = turn;
    }

    /** What a typed {@code ask} submits: the message, with the schema its answer has to fit on it. */
    static TurnRequest request(SessionId sessionId, String message, Class<?> answerType) {
        return new TurnRequest(sessionId, List.of(new ContentPart.Text(message)),
                Map.of(TurnHistory.ANSWER_SCHEMA, TypeSchema.of(answerType).schema().toMap()));
    }

    /**
     * @throws TurnFailedException       for a turn that failed
     * @throws TurnNotCompletedException for a turn that waits, reached the round cap or was cancelled
     */
    static AnsweredTurn of(TurnService turnService, Turn turn) {
        if (turn.failure().isPresent()) {
            throw new TurnFailedException(turn.failure().get(), null);
        }
        if (turn.status() != TurnStatus.COMPLETED) {
            throw new TurnNotCompletedException(outcomeOf(turnService, turn));
        }
        return new AnsweredTurn(turnService, turn);
    }

    String text() {
        return turn.text();
    }

    /** @throws TurnFailedException when the turn gave no answer that fits {@code type} */
    <T> T value(Class<T> type) {
        return TurnHistory.answer(turnService.messages(turn.id()), turn.id().value(), type);
    }

    /**
     * A waiting turn's outcome names what it asks, also where the runtime has recorded none yet — a
     * parked turn keeps no outcome, so its rounds and usage are counted from what it wrote; a turn
     * cancelled while its model was asked has recorded none either.
     */
    private static TurnOutcome outcomeOf(TurnService turnService, Turn turn) {
        if (!turn.waitsForAnswer()) {
            return turn.outcome().orElseGet(() -> TurnOutcome.cancelled(Usage.ZERO, 0));
        }
        TurnProgress soFar = TurnProgress.of(turnService.messages(turn.id()));
        return TurnOutcome.waiting(
                turn.interruptions().stream().map(Interruption::id).collect(Collectors.toUnmodifiableSet()),
                turn.interruptions(), soFar.usage(), soFar.modelRounds());
    }
}
