package ai.mindconnect.agent.host.namespace;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.namespace.domain.Email;
import ai.mindconnect.namespace.port.out.UserEmailResolver;
import ai.mindconnect.user.domain.User;

import java.util.Optional;
import java.util.function.Supplier;

/**
 * Namespaces list people by e-mail; a request carries a user id. The runtime's users are asked per
 * call, because the runtime is made after whoever needs this resolver.
 */
public final class StoredUserEmailResolver implements UserEmailResolver {

    private final Supplier<LocalManagementRuntime> runtimeWithUsersOrNull;

    /** @param runtimeWithUsersOrNull the runtime, or null where the host keeps no users */
    public StoredUserEmailResolver(Supplier<LocalManagementRuntime> runtimeWithUsersOrNull) {
        this.runtimeWithUsersOrNull = runtimeWithUsersOrNull;
    }

    @Override
    public Optional<Email> emailOf(UserId id) {
        return Optional.ofNullable(runtimeWithUsersOrNull.get())
                .flatMap(runtime -> runtime.userService().findUser(id))
                .map(User::email)
                .flatMap(Email::parse);
    }
}
