package ai.mindconnect.agent.loop.adapter.memory;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnMessage;

class InMemoryTurnJournalTest {

    @Test
    void startsEmpty() {
        InMemoryTurnJournal journal = new InMemoryTurnJournal();

        assertThat(journal.load()).isEmpty();
        assertThat(journal.cancelRequested()).isFalse();
    }

    @Test
    void appendGivesEachMessageItsPositionAsId() {
        InMemoryTurnJournal journal = new InMemoryTurnJournal();
        TurnMessage answer = TurnMessage.assistant("Same text").inTurn(TurnId.of("t1"));

        List<TurnMessage> first = journal.append(List.of(answer, answer));
        List<TurnMessage> second = journal.append(List.of(TurnMessage.assistant("Later")));

        assertThat(first).extracting(TurnMessage::id).containsExactly("1", "2");
        assertThat(second).extracting(TurnMessage::id).containsExactly("3");
        assertThat(first.get(0).turnId()).isEqualTo(TurnId.of("t1"));
    }

    @Test
    void loadReturnsEverythingAppendedInOrder() {
        InMemoryTurnJournal journal = new InMemoryTurnJournal();
        journal.append(List.of(TurnMessage.assistant("one")));
        journal.append(List.of(TurnMessage.assistant("two")));

        assertThat(journal.load()).extracting(TurnMessage::text).containsExactly("one", "two");
    }

    @Test
    void loadIsASnapshot() {
        InMemoryTurnJournal journal = new InMemoryTurnJournal();
        List<TurnMessage> before = journal.load();

        journal.append(List.of(TurnMessage.assistant("one")));

        assertThat(before).isEmpty();
    }
}
