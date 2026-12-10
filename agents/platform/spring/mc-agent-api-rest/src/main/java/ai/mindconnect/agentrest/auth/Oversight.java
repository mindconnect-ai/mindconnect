package ai.mindconnect.agentrest.auth;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.plugin.PluginRegistry;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.Optional;

/**
 * The one answer to "may this caller see and manage what other users left in
 * the namespace the request works in" — their sessions' usage, working memory,
 * traces and to-dos, and what agents remember about them — as the
 * installation's access policy gives it: whether the caller may read the
 * sessions of every user ({@link AccessResource.Session#any()}).
 *
 * <p>By the default rules the namespace's overseers may: its admins. The open
 * default namespace, which makes every signed-in user an admin until admins are
 * named, is the exception while sign-in is on: there each user manages the
 * shared configuration but sees only their own data, because several people may
 * sign in. Without sign-in every request is the one dev user, and nothing
 * changes for it. Without a namespace service there are no overseers, and
 * nobody may.
 */
@Component
public class Oversight {

    private final PluginRegistry registry;
    private final CallerAccess access;

    public Oversight(PluginRegistry registry, @Value("${mindconnect.auth.enabled:false}") boolean authEnabled) {
        this.registry = registry;
        this.access = new CallerAccess(registry, !authEnabled);
    }

    /** Whether {@code caller} sees other users' data in the namespace the request works in. */
    public boolean overseesOthers(UserId caller) {
        Optional<ScopeSupplier> scope = registry.find(ScopeSupplier.class);
        return scope.isPresent() && overseesOthers(caller, scope.get().namespace());
    }

    /** Whether {@code caller} sees other users' data in {@code namespace}: for work off a request, which no scope binds. */
    public boolean overseesOthers(UserId caller, Namespace namespace) {
        return access.allows(caller, namespace, AccessAction.READ, AccessResource.Session.any());
    }

    /** Whether {@code caller} sees data that belongs to {@code owner}: their own, or as one who oversees others. */
    public boolean sees(UserId caller, UserId owner) {
        if (caller == null) return false;
        return overseesOthers(caller) || access.allows(caller, AccessAction.READ, new AccessResource.Session(null, owner));
    }

    /**
     * Whether {@code caller} may do {@code action} with {@code what} in the namespace the request works
     * in. Who oversees others reads every session; everybody else what the policy lets them.
     */
    public boolean allows(UserId caller, AccessAction action, AccessResource what) {
        if (what instanceof AccessResource.Session && action == AccessAction.READ && overseesOthers(caller)) return true;
        return access.allows(caller, action, what);
    }
}
