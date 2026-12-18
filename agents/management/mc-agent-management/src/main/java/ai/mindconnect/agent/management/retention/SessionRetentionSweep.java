package ai.mindconnect.agent.management.retention;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionStatus;
import ai.mindconnect.agent.session.domain.StoredMessage;
import ai.mindconnect.agent.session.port.in.TurnService;
import ai.mindconnect.agent.session.port.out.SessionRepository;
import ai.mindconnect.agent.session.port.out.SessionStore;

/**
 * Deletes the session trees of the current namespace that nobody has used for longer than the
 * retention: a session at the top whose own last activity and that of every session under it lies
 * further back. A tree that still works, or waits for an answer, is kept however old it is; a session
 * under another is never deleted alone.
 */
public final class SessionRetentionSweep {

    private static final Logger log = LoggerFactory.getLogger(SessionRetentionSweep.class);

    private final SessionRepository sessionRepository;
    private final SessionStore sessionStore;
    private final TurnService turnService;
    private final SessionManagement sessionManagement;
    private final Duration retention;
    private final ScopeSupplier scope;

    /**
     * @param retention how long a tree without activity is kept; zero or negative keeps every tree
     * @param scope     the namespace swept, as the system: whoever's work calls it, every user's trees are swept
     */
    public SessionRetentionSweep(SessionRepository sessionRepository, SessionStore sessionStore, TurnService turnService,
                                 SessionManagement sessionManagement, Duration retention, ScopeSupplier scope) {
        this.sessionRepository = sessionRepository;
        this.sessionStore = sessionStore;
        this.turnService = turnService;
        this.sessionManagement = sessionManagement;
        this.retention = retention;
        this.scope = scope;
    }

    /**
     * Deletes, in the namespace current now and as the system, every tree idle since before {@code now} less
     * the retention; how many.
     */
    public int sweep(Instant now) {
        if (!retention.isPositive()) {
            return 0;
        }
        return scope.callAsSystem(() -> sweepAll(now));
    }

    private int sweepAll(Instant now) {
        Instant idleSince = now.minus(retention);
        List<Session> sessions = sessionRepository.findAll();
        Map<SessionId, List<Session>> children = sessions.stream().filter(session -> session.parentId().isPresent())
                .collect(Collectors.groupingBy(session -> session.parentId().orElseThrow()));
        int deleted = 0;
        for (Session root : sessions) {
            if (root.parentId().isEmpty() && lastActivity(root, children).isBefore(idleSince)
                    && turnService.getSessionStatus(root.id()) == SessionStatus.IDLE) {
                sessionManagement.delete(root.id());
                deleted++;
            }
        }
        if (deleted > 0) {
            log.info("Session retention: deleted {} session tree(s) without activity for {}", deleted, retention);
        }
        return deleted;
    }

    private Instant lastActivity(Session session, Map<SessionId, List<Session>> children) {
        Instant latest = session.createdAt();
        for (StoredMessage message : sessionStore.getHistory(session.id())) {
            if (message.storedAt() != null && message.storedAt().isAfter(latest)) {
                latest = message.storedAt();
            }
        }
        for (Session child : children.getOrDefault(session.id(), List.of())) {
            Instant ofChild = lastActivity(child, children);
            if (ofChild.isAfter(latest)) {
                latest = ofChild;
            }
        }
        return latest;
    }
}
