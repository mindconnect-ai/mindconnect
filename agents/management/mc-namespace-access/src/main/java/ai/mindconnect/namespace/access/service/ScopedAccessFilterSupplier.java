package ai.mindconnect.namespace.access.service;

import java.util.HashMap;
import java.util.Map;
import java.util.function.Supplier;

import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessFilter;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.domain.AccessPrincipal;
import ai.mindconnect.agent.access.port.in.AccessFilterSupplier;
import ai.mindconnect.agent.access.port.in.AccessPolicy;
import ai.mindconnect.agent.access.port.in.PrincipalResolver;
import ai.mindconnect.agent.scope.Scope;

/**
 * The policy's filter for the scope the supplier answers at each call. The principal — the groups take a
 * look at the namespace — and each filter — the grants do too — are kept for the binding at hand: for the
 * same bound scope on the same thread, and no longer than {@link #FRESH_NANOS}, so a role, a group or a
 * grant given or taken is seen by the next request.
 */
final class ScopedAccessFilterSupplier implements AccessFilterSupplier {

    static final long FRESH_NANOS = 1_000_000_000L;

    private final Supplier<Scope> scope;
    private final PrincipalResolver principalResolver;
    private final AccessPolicy policy;
    private final ThreadLocal<Resolved> last = new ThreadLocal<>();

    ScopedAccessFilterSupplier(Supplier<Scope> scope, PrincipalResolver principalResolver, AccessPolicy policy) {
        this.scope = scope;
        this.principalResolver = principalResolver;
        this.policy = policy;
    }

    @Override
    public AccessFilter filterFor(AccessAction action, Class<? extends AccessResource> type) {
        Resolved resolved = resolved();
        return resolved.filters().computeIfAbsent(action + " " + type.getName(),
                key -> policy.filterFor(resolved.principal(), action, type));
    }

    private Resolved resolved() {
        Scope current = scope.get();
        long now = System.nanoTime();
        Resolved kept = last.get();
        // The same binding is the same scope instance; an equal one bound later is another request.
        if (kept != null && kept.scope() == current && now - kept.at() < FRESH_NANOS) {
            return kept;
        }
        Resolved resolved = new Resolved(current, principalResolver.principalOf(current), now, new HashMap<>());
        last.set(resolved);
        return resolved;
    }

    private record Resolved(Scope scope, AccessPrincipal principal, long at, Map<String, AccessFilter> filters) {
    }
}
