package ai.mindconnect.agent.loop.port.in;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.port.out.TurnJournal;

class TurnContextTest {

    private final TurnJournal journal = new TurnJournal() {
        @Override public List<TurnMessage> load() { return List.of(); }
        @Override public List<TurnMessage> append(List<TurnMessage> messages) { return messages; }
        @Override public TurnMessage updateMessageMetadata(String messageId, UnaryOperator<Map<String, Object>> change) {
            throw new IllegalArgumentException("There is no message " + messageId);
        }
        @Override public boolean cancelRequested() { return false; }
    };

    @Test
    void ofGivesEveryTurnARequestIdOfItsOwnAndNothingToSteerOrAdvise() {
        TurnContext first = TurnContext.of(journal, event -> { });
        TurnContext second = TurnContext.of(journal, event -> { });

        assertThat(first.turnId().value()).isNotBlank().isNotEqualTo(second.turnId());
        assertThat(first.sessionId()).isEqualTo(SessionId.of("local"));
        assertThat(first.journal()).isSameAs(journal);
        assertThat(first.steering().drain()).isEmpty();
        assertThat(first.advisors()).isEmpty();
    }
}
