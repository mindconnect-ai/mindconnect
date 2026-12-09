package ai.mindconnect.agent.access.port.out;

import ai.mindconnect.agent.access.domain.AccessAction;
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
}
