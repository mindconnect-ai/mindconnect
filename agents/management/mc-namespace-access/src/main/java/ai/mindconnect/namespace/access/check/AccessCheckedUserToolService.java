package ai.mindconnect.namespace.access.check;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessDeniedException;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.port.in.AccessGuard;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.user.domain.NewUserTool;
import ai.mindconnect.user.domain.UserTool;
import ai.mindconnect.user.domain.UserToolChange;
import ai.mindconnect.user.domain.UserToolId;
import ai.mindconnect.user.port.in.UserToolService;

/**
 * The users' own tools as whoever the current work runs for may reach them: a user their own; another user's
 * only whoever may {@link AccessAction#MANAGE manage} the namespace, as for its members, and the system.
 * Anyone else is refused with {@link AccessDeniedException}. The access plugin decorates the registry's user
 * tool service with it ({@link AccessCheck}).
 */
final class AccessCheckedUserToolService implements UserToolService {

    private final UserToolService userToolService;
    private final AccessGuard guard;
    private final ScopeSupplier scope;

    AccessCheckedUserToolService(UserToolService userToolService, AccessGuard guard, ScopeSupplier scope) {
        this.userToolService = userToolService;
        this.guard = guard;
        this.scope = scope;
    }

    @Override
    public List<UserTool> getUserTools(UserId userId) {
        require(userId);
        return userToolService.getUserTools(userId);
    }

    @Override
    public List<UserTool> getUserTools(UserId userId, AgentId agentId) {
        require(userId);
        return userToolService.getUserTools(userId, agentId);
    }

    @Override
    public Optional<UserTool> findUserTool(UserId userId, UserToolId id) {
        require(userId);
        return userToolService.findUserTool(userId, id);
    }

    @Override
    public UserTool create(UserId userId, NewUserTool tool) {
        require(userId);
        return userToolService.create(userId, tool);
    }

    @Override
    public Optional<UserTool> update(UserId userId, UserToolId id, UserToolChange change) {
        require(userId);
        return userToolService.update(userId, id, change);
    }

    @Override
    public Optional<UserTool> updateMembers(UserId userId, UserToolId id, Map<String, UserTool.Member> members) {
        require(userId);
        return userToolService.updateMembers(userId, id, members);
    }

    @Override
    public boolean delete(UserId userId, UserToolId id) {
        require(userId);
        return userToolService.delete(userId, id);
    }

    @Override
    public Optional<UserTool> setEnabled(UserId userId, UserToolId id, boolean enabled) {
        require(userId);
        return userToolService.setEnabled(userId, id, enabled);
    }

    private void require(UserId userId) {
        requireOwnOrManager(guard, scope.get(), userId);
    }

    /** Lets a call on {@code userId}'s own things pass for that user, and for whoever may manage the namespace. */
    static void requireOwnOrManager(AccessGuard guard, Scope current, UserId userId) {
        if (current.user() == null || !current.user().equals(userId)) {
            guard.require(AccessAction.MANAGE, AccessResource.Namespace.of(current.namespace().value()));
        }
    }
}
