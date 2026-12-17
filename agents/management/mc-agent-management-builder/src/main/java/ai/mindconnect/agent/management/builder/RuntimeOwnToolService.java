package ai.mindconnect.agent.management.builder;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.BiFunction;
import java.util.function.Supplier;

import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.management.port.in.OwnToolService;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.common.NotFoundException;
import ai.mindconnect.user.domain.NewUserTool;
import ai.mindconnect.user.domain.UserTool;
import ai.mindconnect.user.domain.UserToolChange;
import ai.mindconnect.user.domain.UserToolId;
import ai.mindconnect.user.port.in.UserToolService;

/**
 * The {@link OwnToolService} a {@link PluginManagementRuntime} hands out: each call is the runtime's
 * {@link UserToolService} call for the user of the view's scope at that moment, made in that scope.
 */
final class RuntimeOwnToolService implements OwnToolService {

    private final PluginManagementRuntime runtime;
    private final Supplier<Scope> scope;

    /** @param scope the scope of the view, asked at each call */
    RuntimeOwnToolService(PluginManagementRuntime runtime, Supplier<Scope> scope) {
        this.runtime = runtime;
        this.scope = scope;
    }

    @Override
    public List<UserTool> getUserTools() {
        return call(UserToolService::getUserTools);
    }

    @Override
    public List<UserTool> getUserTools(AgentId agentId) {
        return call((tools, user) -> tools.getUserTools(user, agentId));
    }

    @Override
    public Optional<UserTool> findUserTool(UserToolId id) {
        return call((tools, user) -> tools.findUserTool(user, id));
    }

    @Override
    public UserTool create(NewUserTool tool) {
        return call((tools, user) -> tools.create(user, tool));
    }

    @Override
    public UserTool update(UserToolId id, UserToolChange change) {
        return call((tools, user) -> tools.update(user, id, change)).orElseThrow(() -> missing(id));
    }

    @Override
    public UserTool updateMembers(UserToolId id, Map<String, UserTool.Member> members) {
        return call((tools, user) -> tools.updateMembers(user, id, members)).orElseThrow(() -> missing(id));
    }

    @Override
    public void delete(UserToolId id) {
        if (!call((tools, user) -> tools.delete(user, id))) {
            throw missing(id);
        }
    }

    @Override
    public UserTool setEnabled(UserToolId id, boolean enabled) {
        return call((tools, user) -> tools.setEnabled(user, id, enabled)).orElseThrow(() -> missing(id));
    }

    /**
     * {@code body} on the runtime's user tools for the scope's user, in the scope.
     *
     * @throws IllegalStateException if the scope has no user
     */
    private <T> T call(BiFunction<UserToolService, UserId, T> body) {
        Scope where = scope.get();
        UserId user = where.userIfAny().orElseThrow(() ->
                new IllegalStateException("The scope " + where + " has no user"));
        return runtime.callIn(where, () -> body.apply(runtime.userToolService(), user));
    }

    private static NotFoundException missing(UserToolId id) {
        return NotFoundException.of("User tool", id.value());
    }
}
