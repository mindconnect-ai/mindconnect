package ai.mindconnect.namespace.access.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessChange;
import ai.mindconnect.agent.access.domain.AccessDecision;
import ai.mindconnect.agent.access.port.out.AccessDecisionListener;

/**
 * The decisions worth keeping, in the log: a user who changed, deleted or shaped what belongs to another
 * user at INFO; every refusal, and every look at another user's resource — a listing an admin opens asks
 * once per session — at DEBUG; every change to a namespace's groups and grants at INFO. An installation that keeps an audit trail of its own contributes a listener
 * of its own beside this one.
 */
public final class AccessAuditLog implements AccessDecisionListener {

    private static final Logger log = LoggerFactory.getLogger(AccessAuditLog.class);

    @Override
    public void decided(AccessDecision decision) {
        if (decision.reachesForeignResource()) {
            if (decision.action() == AccessAction.READ || decision.action() == AccessAction.USE) {
                log.debug("{} may {} {}", decision.who(), decision.action(), decision.what());
            } else {
                log.info("{} may {} {}", decision.who(), decision.action(), decision.what());
            }
        } else if (!decision.allowed()) {
            log.debug("{} may not {} {}", decision.who(), decision.action(), decision.what());
        }
    }

    @Override
    public void changed(AccessChange change) {
        log.info("{} changed {}: {}", change.who(), change.what(), change.change());
    }
}
