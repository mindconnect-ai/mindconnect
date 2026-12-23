package ai.mindconnect.agent.api.service.profile;

import java.util.List;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.api.service.auth.RequestRefusedException;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.tool.port.out.UserTimeZone;
import ai.mindconnect.user.domain.User;
import ai.mindconnect.user.port.in.UserService;

/**
 * The caller's own profile: who they are, the time zone their agents read times in, and the variables a config
 * of theirs refers to as {@code ${NAME}}. Always the caller's; a variable's value goes in and never comes back.
 */
public final class ProfileApiService {

    private final ManagementRuntime runtime;

    public ProfileApiService(ManagementRuntime runtime) {
        this.runtime = runtime;
    }

    public ProfileView getProfile() {
        Scope scope = runtime.scope();
        UserId caller = scope.user();
        User user = users().findUser(caller).orElse(null);
        return new ProfileView(caller.value(), user == null ? null : user.displayName(),
                user == null ? null : user.email(), scope.namespace().value(),
                runtime.accessGuard().allows(AccessAction.MANAGE, AccessResource.Namespace.of(scope.namespace().value())),
                users().timeZone(caller).orElse(null), runtime.get(UserTimeZone.class).zoneOf(caller).getId());
    }

    public ProfileView setTimeZone(String timeZone) {
        if (timeZone == null || timeZone.isBlank()) {
            throw new IllegalArgumentException("A time zone is an id such as Europe/Zurich.");
        }
        users().setTimeZone(caller(), timeZone);
        return getProfile();
    }

    public List<VariableView> getVariables() {
        return users().environment(caller()).keySet().stream().sorted().map(VariableView::new).toList();
    }

    public VariableView putVariable(String name, String value) {
        users().putVariable(caller(), name, value);
        return new VariableView(name);
    }

    public void removeVariable(String name) {
        if (!users().removeVariable(caller(), name)) {
            throw new RequestRefusedException(RequestRefusedException.Reason.NOT_FOUND, "No such variable: " + name);
        }
    }

    private UserId caller() {
        return runtime.scope().user();
    }

    private UserService users() {
        return runtime.userService();
    }
}
