package ai.mindconnect.agent.management.port.in;

import java.util.function.Consumer;

import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.domain.SessionAttachment;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.port.in.SessionHandle;
import ai.mindconnect.agent.session.port.in.SessionService;
import ai.mindconnect.agent.session.port.in.TurnService;

/**
 * One open session of a {@link ManagementRuntime}, held by a program: a {@link SessionHandle} that
 * keeps the namespace and the user the session was opened in, and does all it does there — its
 * turns, what was said in it, its listeners, and what is done to it as a managed session (fork,
 * rename, switch agent, attach a file, delete). Whoever holds it needs no {@code runIn}, on whatever
 * thread it is called.
 *
 * <p>The handle is the runtime's: closing the runtime closes every handle still open, the copies
 * {@link #fork()} hands out included. A closed handle does nothing more, as a {@link SessionHandle}:
 * what is done to the session here throws {@link IllegalStateException} too. The runtime makes it; a
 * program only holds it.
 */
public abstract class ManagedSessionHandle extends SessionHandle {

    private final SessionManagement sessionManagement;
    private final AgentManagement agentManagement;

    /**
     * The services given here work in the scope the session was opened in, whichever thread calls
     * them: that is what keeps the handle there.
     *
     * @param closed told once the handle is closed: how the runtime that holds it lets go of it
     */
    protected ManagedSessionHandle(SessionService sessionService, TurnService turnService,
                                   SessionManagement sessionManagement, AgentManagement agentManagement,
                                   Session session, Consumer<SessionHandle> closed) {
        super(sessionService, turnService, session, closed);
        this.sessionManagement = sessionManagement;
        this.agentManagement = agentManagement;
    }

    /** The namespace and the user the session was opened in, where everything done here is done. */
    public abstract Scope getScope();

    /**
     * Opens a handle on another session of the same scope, held by the runtime like this one: how a
     * {@link #fork()} is handed out.
     */
    protected abstract ManagedSessionHandle handOut(SessionId sessionId);

    /**
     * As {@link SessionManagement#fork}: a handle on a new session that starts where this one stands,
     * in the same scope.
     */
    public ManagedSessionHandle fork() {
        requireOpen();
        return handOut(sessionManagement.fork(getSessionId()).id());
    }

    /** As {@link SessionManagement#rename}. */
    public ManagedSession rename(String title) {
        requireOpen();
        return sessionManagement.rename(getSessionId(), title);
    }

    /**
     * As {@link SessionManagement#useAgent}, for the stored agent of that name: the session runs on it
     * from now on, as it stands now.
     *
     * @throws IllegalArgumentException if there is no stored agent of that name
     */
    public ManagedSession useAgent(String agentName) {
        requireOpen();
        AgentId agent = agentManagement.findByName(agentName).orElseThrow(() ->
                new IllegalArgumentException("There is no agent " + agentName)).id();
        return sessionManagement.useAgent(getSessionId(), agent);
    }

    /** As {@link SessionManagement#attachFile}. */
    public ManagedSession attachFile(SessionAttachment file) {
        requireOpen();
        return sessionManagement.attachFile(getSessionId(), file);
    }

    /** As {@link SessionManagement#delete}: the session and every session under it are gone, and the handle is closed. */
    public void delete() {
        requireOpen();
        sessionManagement.delete(getSessionId());
        close();
    }
}
