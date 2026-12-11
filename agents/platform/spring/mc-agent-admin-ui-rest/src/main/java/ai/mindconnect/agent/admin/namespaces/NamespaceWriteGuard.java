package ai.mindconnect.agent.admin.namespaces;

import java.util.Objects;
import java.util.function.Supplier;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.port.in.AccessGuard;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.namespace.port.in.NamespaceService;
import org.springframework.security.access.AccessDeniedException;

/**
 * Asks, at the last place before something is written, whether whoever this
 * work runs for shapes the namespace it would be written into.
 *
 * <p>The navigation does not offer what a user may not do, and the interceptor
 * refuses those routes — but both are about requests. This is about writes,
 * wherever they come from: a tool an agent called, a task the queue picked up,
 * a controller somebody adds next year without asking either of the other two.
 *
 * <p><strong>Work with no user behind it passes.</strong> Start-up seeding,
 * the initial data loader, a migration running as the installation itself —
 * none of that has somebody to ask about, and refusing it would mean an
 * installation that cannot set itself up. The check is "this user may not",
 * never "nobody may".
 *
 * <p>It throws {@link AccessDeniedException}, so a request that got here
 * anyway ends as 403 rather than 500: Spring Security's translation already
 * knows what to do with it.
 */
public class NamespaceWriteGuard {

    private final Supplier<NamespaceService> namespaces;
    private final Supplier<ScopeSupplier> scope;
    private final Supplier<AccessGuard> access;

    private NamespaceWriteGuard(Supplier<NamespaceService> namespaces, Supplier<ScopeSupplier> scope,
                                Supplier<AccessGuard> access) {
        this.namespaces = namespaces;
        this.scope = scope;
        this.access = access;
    }

    /**
     * A guard that finds the namespace service and the scope at the write,
     * for a caller built before either exists. While there is neither there
     * are no namespaces to have roles in, and every write passes.
     *
     * @param access the runtime's access guard, answering {@code null} while there is none
     */
    public static NamespaceWriteGuard deferred(Supplier<NamespaceService> namespaces, Supplier<ScopeSupplier> scope,
                                               Supplier<AccessGuard> access) {
        return new NamespaceWriteGuard(Objects.requireNonNull(namespaces, "namespaces"),
                Objects.requireNonNull(scope, "scope"), Objects.requireNonNull(access, "access"));
    }

    /**
     * Lets the write happen, or refuses it, as the installation's access policy answers whether whoever this
     * work runs for may do {@code action} with {@code resource} — by the default rules, a namespace's
     * managers shape its agents and skills. Without the runtime's access guard, the role decides
     * ({@link #requireAdmin}), and the resource is not made.
     *
     * @param what what is being written, for the message without a guard: "an agent", "a skill"
     * @throws AccessDeniedException when the policy says no
     */
    public void require(AccessAction action, Supplier<AccessResource> resource, String what) {
        AccessGuard guard = access.get();
        if (guard == null) {
            requireAdmin(what);
            return;
        }
        try {
            guard.require(action, resource.get());
        } catch (ai.mindconnect.agent.access.domain.AccessDeniedException denied) {
            throw new AccessDeniedException(denied.getMessage());
        }
    }

    /**
     * Lets the write happen, or refuses it.
     *
     * @param what what is being written, for the message: "an agent", "a workflow"
     * @throws AccessDeniedException when the scope has a user who is not an admin
     *                               of the namespace the write would land in
     */
    public void requireAdmin(String what) {
        NamespaceService namespaceService = this.namespaces.get();
        ScopeSupplier scope = this.scope.get();
        if (namespaceService == null || scope == null) return;
        Scope current = scope.get();
        UserId user = current.user();
        if (user == null) return;
        Namespace namespace = current.namespace();
        if (namespaceService.isAdmin(user, namespace)) return;
        throw new AccessDeniedException("Only an admin of '" + namespace.value()
                + "' may change " + what + " there");
    }
}
