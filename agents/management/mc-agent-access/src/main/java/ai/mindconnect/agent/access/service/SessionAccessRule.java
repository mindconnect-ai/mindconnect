package ai.mindconnect.agent.access.service;

import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.domain.AccessVote;
import ai.mindconnect.agent.access.domain.Principal;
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
    public AccessVote vote(Principal who, AccessAction action, AccessResource what) {
        if (!(what instanceof AccessResource.Session session)) {
            return AccessVote.ABSTAIN;
        }
        if (session.ownerIfAny().filter(who::is).isPresent()) {
            return AccessVote.ALLOW;
        }
        if (!who.overseesNamespace()) {
            return AccessVote.ABSTAIN;
        }
        return switch (action) {
            case READ, DELETE -> AccessVote.ALLOW;
            case USE, WRITE -> adminWritesForeignSessions ? AccessVote.ALLOW : AccessVote.ABSTAIN;
            case MANAGE -> AccessVote.ABSTAIN;
        };
    }
}
