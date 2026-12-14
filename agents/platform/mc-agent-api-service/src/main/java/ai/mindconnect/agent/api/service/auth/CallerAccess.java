package ai.mindconnect.agent.api.service.auth;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessPrincipal;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.domain.TokenGroupAttribute;
import ai.mindconnect.agent.access.port.in.AccessPolicy;
import ai.mindconnect.agent.access.port.in.PrincipalResolver;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.Scope;

import java.util.Optional;

/**
 * The installation's access policy asked for a caller the request names, rather than for whoever the thread's
 * scope runs for — in the namespace the request works in, unless one is named. Other users' data is their
 * sessions' usage, working memory, traces and to-dos, and what agents remember about them; who may see it is whoever
 * may read every user's sessions ({@link AccessResource.Session#any()}), while one session is asked about for itself
 * ({@link #mayDo}), so a rule that keeps it from overseers holds.
 *
 * <p>By the default rules the namespace's admins may see other users' data. The open default namespace, which
 * makes every signed-in user an admin until admins are named, is the exception while sign-in is on: there each user
 * manages the shared configuration but sees only their own data. Without a namespace service nobody may.
 *
 * <p>A request without a caller may do nothing: nobody is never the system.
 *
 * <p>This class guards the outer boundary, the callers that come in over REST and the UIs, so without a policy — a
 * host that wires only some services — a caller reaches only what is theirs. That is deliberately stricter than the runtime's
 * {@link ai.mindconnect.agent.management.port.in.ManagementRuntime#accessGuard()}, which allows everything without the
 * access plugin because it serves code inside the process.
 */
public class CallerAccess {

    private final LocalManagementRuntime runtime;

    public CallerAccess(LocalManagementRuntime runtime) {
        this.runtime = runtime;
    }

    public boolean maySeeOtherUsersData(UserId caller) {
        return maySeeOtherUsersData(caller, requestScope().namespace());
    }

    /** For work off a request, which no scope binds. */
    public boolean maySeeOtherUsersData(UserId caller, Namespace namespace) {
        return mayDo(caller, namespace, AccessAction.READ, AccessResource.Session.any());
    }

    /** Their own, or anyone's to one who may see other users' data. */
    public boolean maySeeDataOf(UserId caller, UserId owner) {
        return maySeeOtherUsersData(caller) || mayDo(caller, AccessAction.READ, new AccessResource.Session(null, owner));
    }

    /** As the policy answers for that very resource: an overseer reads a session where no rule keeps it from them. */
    boolean mayDo(UserId caller, AccessAction action, AccessResource what) {
        return mayDo(caller, requestScope().namespace(), action, what);
    }

    /**
     * The scope the policy asks about {@code caller} in: the namespace the request works in, on the caller's
     * behalf, with the request's token groups only where the caller is the request's user.
     */
    private Scope scopeOf(UserId caller) {
        return TokenGroupAttribute.forUser(requestScope(), caller);
    }

    /**
     * The runtime's management as {@code caller} works with it: in the namespace the request works in, on the
     * caller's behalf, with the request's token groups only where the caller is the request's user — the scope the
     * policy is asked about the caller in.
     */
    public ManagementRuntime managementOf(UserId caller) {
        return runtime.in(scopeOf(caller));
    }

    private boolean mayDo(UserId caller, Namespace namespace, AccessAction action, AccessResource what) {
        if (caller == null || namespace == null) {
            return false;
        }
        Optional<AccessPolicy> policy = accessPolicy();
        if (policy.isEmpty()) {
            return what.ownerIfAny().filter(caller::equals).isPresent();
        }
        Scope scope = scopeOf(caller).withNamespace(namespace);
        AccessPrincipal who = principalResolver().map(resolver -> resolver.principalOf(scope))
                .orElseGet(() -> AccessPrincipal.of(scope));
        return policy.get().allows(who, action, what);
    }

    private Optional<AccessPolicy> accessPolicy() {
        return runtime.find(AccessPolicy.class);
    }

    private Optional<PrincipalResolver> principalResolver() {
        return runtime.find(PrincipalResolver.class);
    }

    private Scope requestScope() {
        return runtime.scopeSupplier().get();
    }
}
