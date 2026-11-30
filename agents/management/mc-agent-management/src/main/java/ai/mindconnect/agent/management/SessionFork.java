package ai.mindconnect.agent.management;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.management.api.domain.ManagedSession;
import ai.mindconnect.agent.management.api.domain.SessionLifecycleEvent;
import ai.mindconnect.agent.plugin.memory.SessionSummaryStore;
import ai.mindconnect.agent.session.api.domain.Session;
import ai.mindconnect.agent.session.api.domain.TurnId;
import ai.mindconnect.agent.session.api.port.out.SessionRepository;
import ai.mindconnect.agent.session.api.port.out.SessionStore;

/**
 * A copy of a managed session that starts where its source stands. The session first, then its whole
 * turns in one append: a copy that was cut off is a session with nothing in it, never one with half a
 * conversation. What makes it a managed session — owner, agent, directories, attached files — is in its
 * metadata and goes along; the title is marked; the summary goes along only where the messages it sums
 * up were copied; the names of the source's sub-agent sessions stay behind. What waits for the source — steering messages, follow-ups — is kept apart from the
 * session and stays with it.
 */
final class SessionFork {

    /** What a fork's title says after its source's: a list shows both, and which one is the copy. */
    static final String MARK = " (fork)";

    private final SessionRepository sessions;
    private final SessionStore store;
    private final SessionLifecycle lifecycle;

    SessionFork(SessionRepository sessions, SessionStore store, SessionLifecycle lifecycle) {
        this.sessions = sessions;
        this.store = store;
        this.lifecycle = lifecycle;
    }

    /** The copy of {@code source} under {@code parentId}, told as an opened session where it has no parent. */
    Session copyOf(Session source, SessionId parentId) {
        Map<String, Object> metadata = new LinkedHashMap<>(source.metadata());
        metadata.remove(SessionSummaryStore.SUMMARY);
        // The source's sub-agent sessions stay the source's: the fork cannot reach them and names its own.
        metadata.remove(Session.SUB_AGENT_SESSION_NAMES);
        // What the source waits for is not the copy's: the copy is found idle until a turn of its own begins.
        metadata.remove(ManagedSession.STATUS);
        if (source.metadata().get(ManagedSession.TITLE) instanceof String title && !title.isBlank()) {
            metadata.put(ManagedSession.TITLE, title + MARK);
        }
        Session copy = new Session(SessionId.of(UUID.randomUUID().toString()), source.userId(), parentId,
                source.agent(), metadata, Instant.now());
        sessions.create(copy);
        Set<TurnId> underWay = lifecycle.runningTurn(source.id()).map(turn -> Set.of(turn.id())).orElse(Set.of());
        List<TurnMessage> copied = store.copyWholeTurns(source.id(), copy.id(), underWay);
        new SessionSummaryStore(() -> store).find(source.id())
                .filter(summary -> copied.stream().anyMatch(message -> summary.throughMessageId().equals(message.id())))
                .ifPresent(summary -> store.update(copy.id(),
                        session -> session.withMetadata(SessionSummaryStore.SUMMARY, SessionSummaryStore.stored(summary))));
        Session forked = sessions.find(copy.id()).orElseThrow();
        // As for open: a session under another one makes no list of the user's grow.
        if (parentId == null) {
            lifecycle.tell(forked.userId(), new SessionLifecycleEvent.Opened(forked.id(), agentIdOf(forked),
                    (String) forked.metadata().getOrDefault(ManagedSession.TYPE, ManagedSession.CHAT)));
        }
        return forked;
    }

    private static AgentId agentIdOf(Session session) {
        return session.metadata().get(ManagedSession.AGENT_ID) instanceof String id ? AgentId.of(id) : null;
    }
}
