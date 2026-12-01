package ai.mindconnect.agent.session.service;

import java.util.List;
import java.util.function.BooleanSupplier;

import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.port.out.TurnJournal;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.session.port.out.SessionStore;

/**
 * The loop's journal of one turn: the session's messages in the
 * {@link SessionStore}, and the cancel as the turn's task knows it. Rounds
 * and their cost are counted from the messages, as the journal does by
 * default.
 */
public final class StoredTurnJournal implements TurnJournal {

    private final SessionStore sessionStore;
    private final SessionId sessionId;
    private final BooleanSupplier cancelRequested;

    public StoredTurnJournal(SessionStore sessionStore, SessionId sessionId, BooleanSupplier cancelRequested) {
        this.sessionStore = sessionStore;
        this.sessionId = sessionId;
        this.cancelRequested = cancelRequested;
    }

    @Override
    public List<TurnMessage> load() {
        return sessionStore.messages(sessionId);
    }

    @Override
    public List<TurnMessage> append(List<TurnMessage> messages) {
        return sessionStore.append(sessionId, messages);
    }

    @Override
    public boolean cancelRequested() {
        return cancelRequested.getAsBoolean();
    }
}
