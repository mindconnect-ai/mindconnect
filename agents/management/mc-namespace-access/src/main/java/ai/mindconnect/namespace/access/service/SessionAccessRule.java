package ai.mindconnect.namespace.access.service;

import java.util.Optional;

import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessFilter;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.domain.AccessVote;
import ai.mindconnect.agent.access.domain.AccessPrincipal;
import ai.mindconnect.agent.access.port.out.AccessRule;

/**
 * Sessions: the owner does everything with their own; the namespace's overseer reads and deletes the
 * others', and changes them only where the installation lets admins write into other users'
 * conversations. Everybody else has no say here.
 */
final class SessionAccessRule implements AccessRule {

    private final boolean adminWritesForeignSessions;

    SessionAccessRule(boolean adminWritesForeignSessions) {
        this.adminWritesForeignSessions = adminWritesForeignSessions;
    }

    @Override
    public AccessVote vote(AccessPrincipal who, AccessAction action, AccessResource what) {
        if (!(what instanceof AccessResource.Session session)) {
            return AccessVote.ABSTAIN;
        }
        if (session.ownerIfAny().filter(who::is).isPresent()) {
            return AccessVote.ALLOW;
        }
        if (!who.overseesNamespace()) {
            return AccessVote.ABSTAIN;
        }
        return oversees(action) ? AccessVote.ALLOW : AccessVote.ABSTAIN;
    }

    /** Every session to an overseer where it may {@code action} them, else the principal's own. */
    @Override
    public Optional<AccessFilter> narrow(AccessPrincipal who, AccessAction action, Class<? extends AccessResource> type) {
        if (type != AccessResource.Session.class) {
            return Optional.of(AccessFilter.none());
        }
        if (who.overseesNamespace() && oversees(action)) {
            return Optional.of(AccessFilter.all());
        }
        return Optional.of(who.userIfAny().map(AccessFilter::ownedBy).orElseGet(AccessFilter::none));
    }

    private boolean oversees(AccessAction action) {
        return switch (action) {
            case READ, DELETE -> true;
            case USE, WRITE -> adminWritesForeignSessions;
            case MANAGE -> false;
        };
    }
}
