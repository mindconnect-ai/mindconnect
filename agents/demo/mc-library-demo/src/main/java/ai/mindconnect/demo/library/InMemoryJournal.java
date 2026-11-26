package ai.mindconnect.demo.library;

import java.util.ArrayList;
import java.util.List;

import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.port.out.TurnJournal;

/**
 * The conversation in a list. One journal holds every turn of the conversation,
 * so the second question is asked with the first one's answer in view.
 */
final class InMemoryJournal implements TurnJournal {

    private final List<TurnMessage> messages = new ArrayList<>();

    InMemoryJournal() {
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
    public boolean cancelRequested() {
        return false;
    }
}
