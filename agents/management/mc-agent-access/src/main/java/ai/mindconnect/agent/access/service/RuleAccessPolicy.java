package ai.mindconnect.agent.access.service;

import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessDecision;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.domain.AccessVote;
import ai.mindconnect.agent.access.domain.Principal;
import ai.mindconnect.agent.access.port.in.AccessPolicy;
import ai.mindconnect.agent.access.port.out.AccessDecisionListener;
import ai.mindconnect.agent.access.port.out.AccessRule;

/**
 * The policy of the rules: asked in their order, the first that does not abstain decides, and where none
 * decides the answer is no — a question nobody thought of is refused, not let through. Every decision is
 * told to the listeners; one that fails is logged and changes nothing.
 */
public final class RuleAccessPolicy implements AccessPolicy {

    private static final Logger log = LoggerFactory.getLogger(RuleAccessPolicy.class);

    private final List<AccessRule> rules;
    private final List<AccessDecisionListener> listeners;

    public RuleAccessPolicy(List<AccessRule> rules, List<AccessDecisionListener> listeners) {
        this.rules = List.copyOf(rules);
        this.listeners = List.copyOf(listeners);
    }

    @Override
    public boolean allows(Principal who, AccessAction action, AccessResource what) {
        boolean allowed = decide(who, action, what);
        AccessDecision decision = AccessDecision.of(who, action, what, allowed);
        for (AccessDecisionListener listener : listeners) {
            try {
                listener.decided(decision);
            } catch (RuntimeException e) {
                // A listener records; what it fails to record must not turn a decision around.
                log.warn("An access decision listener failed on {}: {}", decision, e.getMessage(), e);
            }
        }
        return allowed;
    }

    private boolean decide(Principal who, AccessAction action, AccessResource what) {
        for (AccessRule rule : rules) {
            AccessVote vote = rule.vote(who, action, what);
            if (vote != AccessVote.ABSTAIN) {
                return vote == AccessVote.ALLOW;
            }
        }
        return false;
    }
}
