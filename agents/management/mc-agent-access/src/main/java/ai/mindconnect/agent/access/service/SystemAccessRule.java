package ai.mindconnect.agent.access.service;

import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.domain.AccessVote;
import ai.mindconnect.agent.access.domain.Principal;
import ai.mindconnect.agent.access.port.out.AccessRule;

/** The system — a job, a migration, the command line — acts for the whole namespace and may do anything. */
final class SystemAccessRule implements AccessRule {

    @Override
    public AccessVote vote(Principal who, AccessAction action, AccessResource what) {
        return who.isSystem() ? AccessVote.ALLOW : AccessVote.ABSTAIN;
    }
}
