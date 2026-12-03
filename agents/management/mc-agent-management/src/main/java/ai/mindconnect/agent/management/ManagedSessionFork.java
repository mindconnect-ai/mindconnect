package ai.mindconnect.agent.management;

import java.time.Instant;
import java.util.UUID;

import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.domain.SessionLifecycleEvent;
import ai.mindconnect.agent.plugin.memory.SessionSummaryStore;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.port.out.SessionRepository;
import ai.mindconnect.agent.session.port.out.SessionStore;
import ai.mindconnect.agent.session.service.SessionFork;

/**
 * A fork of a managed session: the session level's {@link SessionFork}, and what makes the copy a
 * managed session besides. The status kept for the source stays behind, so the copy is found idle
 * until a turn of its own begins; the summary goes along only where the messages it sums up were copied.
 */
final class ManagedSessionFork {

    /** What a fork's title says after its source's: a list shows both, and which one is the copy. */
    static final String MARK = " (fork)";

    private final SessionRepository sessionRepository;
    private final SessionStore store;
    private final SessionLifecycle lifecycle;
    private final SessionFork fork;

    ManagedSessionFork(SessionRepository sessionRepository, SessionStore store, SessionLifecycle lifecycle) {
        this.sessionRepository = sessionRepository;
        this.store = store;
        this.lifecycle = lifecycle;
        this.fork = new SessionFork(store, lifecycle::unfinishedTurn);
    }

    /**
     * The fork {@code spec} describes ({@link SessionSpec#forkOf}), told as an opened session where
     * it has no parent.
     */
    Session open(SessionSpec spec) {
        SessionId source = spec.source().orElseThrow();
        Session copy = fork.keep(managed(new Session(SessionId.of(UUID.randomUUID().toString()), spec.userId(),
                spec.parentId(), spec.agent(), spec.metadata(), Instant.now())), source);
        SessionSummaryStore sessionSummaryStore = new SessionSummaryStore(() -> store);
        sessionSummaryStore.find(source)
                .filter(summary -> store.messages(copy.id()).stream()
                        .anyMatch(message -> summary.throughMessageId().equals(message.id())))
                .ifPresent(summary -> sessionSummaryStore.save(copy.id(), summary));
        Session forked = sessionRepository.find(copy.id()).orElseThrow();
        // As for open: a session under another one makes no list of the user's grow.
        if (forked.parentId().isEmpty()) {
            lifecycle.tell(forked.userId(), new SessionLifecycleEvent.Opened(forked.id(), agentIdOf(forked),
                    (String) forked.metadata().getOrDefault(ManagedSession.TYPE, ManagedSession.CHAT)));
        }
        return forked;
    }

    /**
     * The copy as a managed session of its own, before it is kept, so it is never seen with what it
     * was not to have: the source's status stays behind, its title is marked, and the summary is put
     * back once its messages are there.
     */
    private static Session managed(Session copy) {
        Session kept = copy.withoutMetadata(SessionSummaryStore.SUMMARY).withoutMetadata(ManagedSession.STATUS);
        return copy.metadata().get(ManagedSession.TITLE) instanceof String title && !title.isBlank()
                ? kept.withMetadata(ManagedSession.TITLE, title + MARK) : kept;
    }

    private static AgentId agentIdOf(Session session) {
        return session.metadata().get(ManagedSession.AGENT_ID) instanceof String id ? AgentId.of(id) : null;
    }
}
