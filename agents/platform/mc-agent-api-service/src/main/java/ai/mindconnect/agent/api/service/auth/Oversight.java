package ai.mindconnect.agent.api.service.auth;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessPrincipal;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.domain.TokenGroupAttribute;
import ai.mindconnect.agent.access.port.in.AccessPolicy;
import ai.mindconnect.agent.access.port.in.PrincipalResolver;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.Scope;

import java.util.Optional;

/**
 * The one answer to "may this caller see and manage what other users left in
 * the namespace the request works in" — their sessions' usage, working memory,
 * traces and to-dos, and what agents remember about them — as the
 * installation's access policy gives it: whether the caller may read the
 * sessions of every user ({@link AccessResource.Session#any()}). Whether one session may be read is
 * asked of the policy for that session ({@link #allows}), so a rule that keeps it from overseers holds.
 *
 * <p>By the default rules the namespace's overseers may: its admins. The open
 * default namespace, which makes every signed-in user an admin until admins are
 * named, is the exception while sign-in is on: there each user manages the
 * shared configuration but sees only their own data, because several people may
 * sign in. Without sign-in every request is the one dev user, and nothing
 * changes for it. Without a namespace service there are no overseers, and
 * nobody may.
 *
 * <p>The policy is asked for the caller in the scope of the request ({@link #scopeOf}), with the principal
 * resolver the runtime provides. A request without a caller may do nothing: nobody is never the system. On a
 * runtime without a policy — a host that wires only some services — a caller reaches only what is theirs.
 */
public class Oversight {

    private final ManagementRuntime runtime;

    public Oversight(ManagementRuntime runtime) {
        this.runtime = runtime;
    }

    /** Whether {@code caller} sees other users' data in the namespace the request works in. */
    public boolean overseesOthers(UserId caller) {
        return overseesOthers(caller, requestScope().namespace());
    }

    /** Whether {@code caller} sees other users' data in {@code namespace}: for work off a request, which no scope binds. */
    public boolean overseesOthers(UserId caller, Namespace namespace) {
        return allows(caller, namespace, AccessAction.READ, AccessResource.Session.any());
    }

    /** Whether {@code caller} sees data that belongs to {@code owner}: their own, or as one who oversees others. */
    public boolean sees(UserId caller, UserId owner) {
        if (caller == null) return false;
        return overseesOthers(caller) || allows(caller, AccessAction.READ, new AccessResource.Session(null, owner));
    }

    /**
     * Whether {@code caller} may do {@code action} with {@code what} in the namespace the request works
     * in, as the policy answers for that very resource: an overseer reads a session where no rule keeps
     * that one from them.
     */
    public boolean allows(UserId caller, AccessAction action, AccessResource what) {
        return allows(caller, requestScope().namespace(), action, what);
    }

    /**
     * The scope the policy asks about {@code caller} in: the namespace the request works in, on the caller's
     * behalf, with the request's token groups only where the caller is the request's user.
     */
    Scope scopeOf(UserId caller) {
        return TokenGroupAttribute.forUser(requestScope(), caller);
    }

    private boolean allows(UserId caller, Namespace namespace, AccessAction action, AccessResource what) {
        if (caller == null || namespace == null) {
            return false;
        }
        Optional<AccessPolicy> policy = runtime.find(AccessPolicy.class);
        if (policy.isEmpty()) {
            return what.ownerIfAny().filter(caller::equals).isPresent();
        }
        Scope scope = scopeOf(caller).withNamespace(namespace);
        AccessPrincipal who = runtime.find(PrincipalResolver.class).map(resolver -> resolver.principalOf(scope))
                .orElseGet(() -> AccessPrincipal.of(scope));
        return policy.get().allows(who, action, what);
    }

    private Scope requestScope() {
        return runtime.current().scope();
    }
}
