package ai.mindconnect.namespace.access.check;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessDeniedException;
import ai.mindconnect.agent.access.domain.AccessPrincipal;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.port.in.AccessGuard;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.scope.ScopeSupplier;

/**
 * A guard with a few rules of its own, for whoever the scope's work runs for: the system does everything; a
 * user everything with their own sessions; {@link #OVERSEER} reads and deletes everybody's; the agent
 * {@link #VAULT} is {@link #OWNER}'s alone to use, the agent {@link #SECRET} theirs alone to read and use;
 * {@link #OWNER} and {@link #MANAGER} manage agents, {@link #MINE_MANAGER} those named {@code mine-*}, nobody
 * else any; the model {@link #PREMIUM} is {@link #OWNER}'s alone to use.
 */
final class RuleGuard implements AccessGuard {

    static final UserId OWNER = UserId.of("ada");
    static final UserId OVERSEER = UserId.of("carol");
    /** Manages every agent, and reads all but {@link #SECRET}. */
    static final UserId MANAGER = UserId.of("max");
    static final UserId MINE_MANAGER = UserId.of("mia");
    static final String VAULT = "vault";
    static final String SECRET = "secret";
    static final String PREMIUM = "premium";

    private final ScopeSupplier scope;

    RuleGuard(ScopeSupplier scope) {
        this.scope = scope;
    }

    @Override
    public boolean allows(AccessAction action, AccessResource what) {
        return allows(scope.get().user(), action, what);
    }

    @Override
    public boolean allows(UserId user, AccessAction action, AccessResource what) {
        if (user == null) {
            return true;
        }
        return switch (what) {
            case AccessResource.Session session -> session.ownerIfAny().filter(user::equals).isPresent()
                    || (user.equals(OVERSEER) && (action == AccessAction.READ || action == AccessAction.DELETE));
            case AccessResource.Agent agent -> switch (action) {
                case MANAGE -> user.equals(OWNER) || user.equals(MANAGER)
                        || user.equals(MINE_MANAGER) && agent.name().startsWith("mine-");
                case USE -> !(agent.name().equals(VAULT) || agent.name().equals(SECRET)) || user.equals(OWNER);
                case READ -> !agent.name().equals(SECRET) || user.equals(OWNER);
                default -> false;
            };
            case AccessResource.LlmConfig config -> action == AccessAction.USE
                    && (!config.name().equals(PREMIUM) || user.equals(OWNER));
            default -> false;
        };
    }

    @Override
    public void require(AccessAction action, AccessResource what) {
        if (!allows(action, what)) {
            Scope current = scope.get();
            throw new AccessDeniedException(AccessPrincipal.of(current), action, what);
        }
    }
}
