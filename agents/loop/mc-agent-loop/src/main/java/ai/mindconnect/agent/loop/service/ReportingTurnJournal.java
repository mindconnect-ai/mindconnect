package ai.mindconnect.agent.loop.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;

import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.TurnProgress;
import ai.mindconnect.agent.loop.domain.TurnStreamEvent;
import ai.mindconnect.agent.loop.port.out.TurnEventListener;
import ai.mindconnect.agent.loop.port.out.TurnJournal;

/**
 * A turn's journal as the loop holds it while it runs the turn: read once, and from then on in
 * step with whatever is written through it — by the loop, by a round, by a call's listener. Each
 * message is stored first, then taken into the history the loop turns its rounds over, then
 * reported. Durable first, visible after, so a watcher never sees something a reload would not
 * show; and one way for every message of the turn.
 */
final class ReportingTurnJournal implements TurnJournal {

    private final TurnJournal journal;
    private final List<TurnMessage> history;
    private final TurnEventListener turnEventListener;

    /** @param turnEventListener told of every message once it is stored */
    ReportingTurnJournal(TurnJournal journal, TurnEventListener turnEventListener) {
        this.journal = journal;
        this.history = new ArrayList<>(journal.load());
        this.turnEventListener = turnEventListener;
    }

    /** The conversation as read when the turn was taken up, with everything written here since. */
    @Override
    public synchronized List<TurnMessage> load() {
        return List.copyOf(history);
    }

    /** A tool call and a result are reported as their events first, then the message itself. */
    @Override
    public synchronized List<TurnMessage> append(List<TurnMessage> messages) {
        List<TurnMessage> stored = journal.append(messages);
        history.addAll(stored);
        stored.forEach(message -> {
            TurnStreamEvent.toolEventsOf(message).forEach(turnEventListener::onEvent);
            turnEventListener.onEvent(new TurnStreamEvent.MessageWritten(message));
        });
        return stored;
    }

    /** The changed message replaces the one of its id in the history and is reported again. */
    @Override
    public synchronized TurnMessage updateMessageMetadata(String messageId, UnaryOperator<Map<String, Object>> change) {
        TurnMessage changed = journal.updateMessageMetadata(messageId, change);
        history.replaceAll(message -> messageId.equals(message.id()) ? changed : message);
        turnEventListener.onEvent(new TurnStreamEvent.MessageWritten(changed));
        return changed;
    }

    @Override
    public TurnProgress progress() {
        return journal.progress();
    }

    @Override
    public boolean cancelRequested() {
        return journal.cancelRequested();
    }
}
