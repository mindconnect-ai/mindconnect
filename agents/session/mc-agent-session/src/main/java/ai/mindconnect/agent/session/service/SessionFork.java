package ai.mindconnect.agent.session.service;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.port.out.SessionStore;

/**
 * Makes a session a copy of another that starts where its source stands. The session first, then
 * what the source said in one append ({@link SessionStore#copyMessages}): a copy that was cut off is
 * a session with nothing in it, never one with half a conversation. What the copy is — its user,
 * agent and metadata — is its maker's business ({@code SessionSpec.forkOf}). A turn of the source
 * that has not ended goes along with what it has finished and ends there in the copy: what it does
 * and asks right now stays the source's, and so does what waits for the source — steering messages,
 * follow-ups — which is kept apart from the session.
 */
public final class SessionFork {

    private final SessionStore sessionStore;

    public SessionFork(SessionStore sessionStore) {
        this.sessionStore = sessionStore;
    }

    /** Keeps {@code copy} and gives it what {@code source} said; the copy as kept. */
    public Session keep(Session copy, SessionId source) {
        sessionStore.insert(copy);
        sessionStore.copyMessages(source, copy.id());
        return copy;
    }
}
