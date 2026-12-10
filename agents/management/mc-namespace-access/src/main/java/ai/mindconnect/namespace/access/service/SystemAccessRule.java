package ai.mindconnect.namespace.access.service;

import java.util.Optional;

import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessFilter;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.domain.AccessVote;
import ai.mindconnect.agent.access.domain.AccessPrincipal;
import ai.mindconnect.agent.access.port.out.AccessRule;

/** The system — a job, a migration, the command line — acts for the whole namespace and may do anything. */
final class SystemAccessRule implements AccessRule {

    @Override
    public AccessVote vote(AccessPrincipal who, AccessAction action, AccessResource what) {
        return who.isSystem() ? AccessVote.ALLOW : AccessVote.ABSTAIN;
    }

    @Override
    public Optional<AccessFilter> narrow(AccessPrincipal who, AccessAction action, Class<? extends AccessResource> type) {
        return Optional.of(who.isSystem() ? AccessFilter.all() : AccessFilter.none());
    }
}
