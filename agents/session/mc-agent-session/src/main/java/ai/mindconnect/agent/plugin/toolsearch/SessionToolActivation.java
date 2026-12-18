package ai.mindconnect.agent.plugin.toolsearch;

import java.util.Collection;
import ai.mindconnect.agent.session.domain.SessionMetadataList;
import ai.mindconnect.agent.session.port.out.ToolActivation;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.function.Supplier;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.session.port.out.SessionStore;

/**
 * The tools a session has found, kept in the session's own metadata: they
 * survive a restart wherever the session does, without a store of their own.
 */
public final class SessionToolActivation implements ToolActivation {

    /** The key in a session's metadata: the names of the held-back tools the session has found. */
    public static final String ACTIVATED_TOOLS = "activatedTools";

    private static final SessionMetadataList ACTIVATED = new SessionMetadataList(ACTIVATED_TOOLS);

    private final Supplier<SessionStore> sessions;

    public SessionToolActivation(Supplier<SessionStore> sessions) {
        this.sessions = sessions;
    }

    @Override
    public Set<String> activated(SessionId sessionId) {
        return sessions.get().findById(sessionId)
                .<Set<String>>map(session -> new LinkedHashSet<>(ACTIVATED.names(session)))
                .orElse(Set.of());
    }

    @Override
    public void activate(SessionId sessionId, Collection<String> toolNames) {
        sessions.get().update(sessionId, session -> ACTIVATED.withAdded(session, toolNames));
    }
}
