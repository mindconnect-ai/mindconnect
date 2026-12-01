package ai.mindconnect.agent.loop.domain;

import java.util.List;

/**
 * How far a turn has come: the model rounds it has turned and what they
 * cost. Counted from the usage every model-call message carries
 * ({@link TurnMessage#usage()}), so no counter can disagree with the messages
 * after a crash. Feed it {@link TurnHistory#currentTurn(List)}.
 */
public record TurnProgress(int modelRounds, Usage usage) {

    public static TurnProgress of(List<TurnMessage> episode) {
        int modelRounds = 0;
        Usage usage = Usage.ZERO;
        for (TurnMessage message : episode) {
            if (message.usage().isPresent()) {
                modelRounds++;
                usage = usage.plus(message.usage().get());
            }
        }
        return new TurnProgress(modelRounds, usage);
    }
}
