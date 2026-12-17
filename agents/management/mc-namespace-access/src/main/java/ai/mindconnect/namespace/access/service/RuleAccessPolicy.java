package ai.mindconnect.namespace.access.service;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessChange;
import ai.mindconnect.agent.access.domain.AccessDecision;
import ai.mindconnect.agent.access.domain.AccessFilter;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.domain.AccessVote;
import ai.mindconnect.agent.access.domain.AccessPrincipal;
import ai.mindconnect.agent.access.port.in.AccessPolicy;
import ai.mindconnect.agent.access.port.out.AccessAuditListener;
import ai.mindconnect.agent.access.port.out.AccessRule;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The policy of the rules: asked in their order, the first that does not abstain decides, and where none
 * decides the answer is no — a question nobody thought of is refused, not let through. Nobody — neither a
 * user nor the system — is refused everything before any rule is asked: the rules speak for users and the
 * system, and one that lets every user read would otherwise let an anonymous request read too. Every decision is
 * told to the listeners, and so is every change to who may do what; one that fails is logged and changes
 * nothing.
 */
public final class RuleAccessPolicy implements AccessPolicy {

    private static final Logger log = LoggerFactory.getLogger(RuleAccessPolicy.class);

    private final List<AccessRule> rules;
    private final List<AccessAuditListener> listeners;

    public RuleAccessPolicy(List<AccessRule> rules, List<AccessAuditListener> listeners) {
        this.rules = List.copyOf(rules);
        this.listeners = List.copyOf(listeners);
    }

    @Override
    public boolean allows(AccessPrincipal who, AccessAction action, AccessResource what) {
        boolean allowed = decide(who, action, what);
        AccessDecision decision = AccessDecision.of(who, action, what, allowed);
        tell(decision, listener -> listener.onDecided(decision));
        return allowed;
    }

    @Override
    public void changed(AccessChange change) {
        tell(change, listener -> listener.onChanged(change));
    }

    private void tell(Object what, Consumer<AccessAuditListener> told) {
        for (AccessAuditListener listener : listeners) {
            try {
                told.accept(listener);
            } catch (RuntimeException e) {
                // A listener records; what it fails to record must not turn a decision around.
                log.warn("An access audit listener failed on {}: {}", what, e.getMessage(), e);
            }
        }
    }

    /**
     * What any rule lets through: of each rule that concerns the kind what it {@linkplain AccessRule#narrow
     * narrows} to, and every one, imprecise, of a rule that cannot say. A refusal is not subtracted — the
     * check of each one does that — so a rule can cost speed here, never widen what is reached.
     */
    @Override
    public AccessFilter filterFor(AccessPrincipal who, AccessAction action, Class<? extends AccessResource> type) {
        if (who.isNobody()) {
            return AccessFilter.none();
        }
        List<AccessFilter> narrowed = new ArrayList<>();
        for (AccessRule rule : rules) {
            if (!rule.concerns(type)) {
                continue;
            }
            narrowed.add(rule.narrow(who, action, type).orElseGet(AccessFilter::allImprecise));
        }
        return AccessFilter.anyOf(narrowed);
    }

    private boolean decide(AccessPrincipal who, AccessAction action, AccessResource what) {
        if (who.isNobody()) {
            return false;
        }
        for (AccessRule rule : rules) {
            // One that does not concern the kind abstains on it, and is not asked.
            if (!rule.concerns(what.getClass())) {
                continue;
            }
            AccessVote vote = rule.vote(who, action, what);
            if (vote != AccessVote.ABSTAIN) {
                return vote == AccessVote.ALLOW;
            }
        }
        return false;
    }
}
