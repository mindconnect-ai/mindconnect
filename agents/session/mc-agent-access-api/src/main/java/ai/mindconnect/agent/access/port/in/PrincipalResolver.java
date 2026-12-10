package ai.mindconnect.agent.access.port.in;

import ai.mindconnect.agent.access.domain.AccessPrincipal;
import ai.mindconnect.agent.scope.Scope;

/** Who a scope stands for: its user in its namespace, with the groups every {@code GroupProvider} puts them in. */
public interface PrincipalResolver {

    /** The scope's principal; one without a user is the system, in no group. */
    AccessPrincipal principalOf(Scope scope);
}
