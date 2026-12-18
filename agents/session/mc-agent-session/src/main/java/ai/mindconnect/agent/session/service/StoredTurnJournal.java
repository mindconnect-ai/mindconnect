package ai.mindconnect.agent.session.service;

import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.UnaryOperator;

import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.port.out.TurnJournal;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.session.port.out.SessionStore;

/**
 * The loop's journal of one turn: the session's messages in the
 * {@link SessionStore}, and the cancel as the turn's task knows it. Rounds
 * and their cost are counted from the messages, as the journal does by
 * default. What a call asks somebody outside is read, written and answered
 * where the call runs — its own task, which reads the session's messages —
 * so the turn's loop needs none of it and is handed the history without:
 * to its rounds a call that asks is one that takes its time. This is the one
 * place where a session hands its history on without the questions, so the
 * loop's advisors, the hooks and plugins that read a model call's history,
 * and the model never see one — nor does whoever reads a session's history
 * as a turn does.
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
        return sessionStore.findMessages(sessionId).stream()
                .filter(message -> message.type() != TurnMessage.Type.INTERRUPTION)
                .toList();
    }

    @Override
    public List<TurnMessage> append(List<TurnMessage> messages) {
        return sessionStore.append(sessionId, messages);
    }

    @Override
    public TurnMessage updateMessageMetadata(String messageId, UnaryOperator<Map<String, Object>> change) {
        return sessionStore.updateMessageMetadata(sessionId, messageId, change);
    }

    @Override
    public boolean cancelRequested() {
        return cancelRequested.getAsBoolean();
    }
}
