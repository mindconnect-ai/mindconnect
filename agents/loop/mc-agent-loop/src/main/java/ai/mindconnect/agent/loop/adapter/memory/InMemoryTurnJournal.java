package ai.mindconnect.agent.loop.adapter.memory;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;

import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.port.out.TurnJournal;

/**
 * A conversation kept in a list, for a program that needs no storage. One
 * journal can hold every turn of a conversation, so a later question is asked
 * with the earlier answers in view. Ids are the position in the list, from 1.
 */
public final class InMemoryTurnJournal implements TurnJournal {

    private final List<TurnMessage> messages = new ArrayList<>();

    public InMemoryTurnJournal() {
    }

    @Override
    public synchronized List<TurnMessage> load() {
        return List.copyOf(messages);
    }

    @Override
    public synchronized List<TurnMessage> append(List<TurnMessage> added) {
        List<TurnMessage> stored = new ArrayList<>();
        for (TurnMessage message : added) {
            TurnMessage withId = message.stored(String.valueOf(messages.size() + 1));
            messages.add(withId);
            stored.add(withId);
        }
        return stored;
    }

    @Override
    public synchronized TurnMessage updateMessageMetadata(String messageId, UnaryOperator<Map<String, Object>> change) {
        for (int i = 0; i < messages.size(); i++) {
            if (messageId.equals(messages.get(i).id())) {
                TurnMessage changed = messages.get(i).withMetadata(change.apply(messages.get(i).metadata()));
                messages.set(i, changed);
                return changed;
            }
        }
        throw new IllegalArgumentException("There is no message " + messageId);
    }

    @Override
    public boolean cancelRequested() {
        return false;
    }
}
