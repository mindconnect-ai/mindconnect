package ai.mindconnect.agent.access.port.out;

import java.util.Optional;

import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessFilter;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.domain.AccessVote;
import ai.mindconnect.agent.access.domain.Principal;

/**
 * One line of who may do what, contributed by a plugin. The default policy asks the rules in their order
 * ({@code Ordered}: the lower first; the installation's own stand last) and the first that does not
 * abstain decides; where none decides, the answer is no. A rule decides from what it is given — the
 * principal's groups, the resource's owner — and looks nothing up.
 */
@FunctionalInterface
public interface AccessRule {

    AccessVote vote(Principal who, AccessAction action, AccessResource what);

    /**
     * Which resources of {@code type} this rule lets {@code who} {@code action}, as a filter a store can
     * query by: at least every one it votes {@link AccessVote#ALLOW} for — more costs speed, never access,
     * since each one is still checked. Empty, as by default, where the rule cannot say: then the store loads
     * them all and the check of each decides. A rule that only refuses or abstains for {@code who} says
     * {@link AccessFilter#none()}.
     */
    default Optional<AccessFilter> narrow(Principal who, AccessAction action, Class<? extends AccessResource> type) {
        return Optional.empty();
    }
}
