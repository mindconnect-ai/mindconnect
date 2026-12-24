package ai.mindconnect.agent.admin.shell;

import ai.mindconnect.shell.contribution.ShellViewer;
import ai.mindconnect.shell.identity.ShellUser;
import ai.mindconnect.shell.identity.ShellUserService;
import ai.mindconnect.user.port.in.UserService;

import java.time.Instant;
import java.util.List;

/** The shell's people are mindconnect's userService, so both show the same ones. */
final class AdminShellUserService implements ShellUserService {

    private final UserService userService;

    AdminShellUserService(UserService userService) {
        this.userService = userService;
    }

    /** Nothing to do: mindconnect records a sign-in itself, on the request, with the provider's identity. */
    @Override
    public void recordSignIn(ShellViewer viewer, String email) {
    }

    @Override
    public List<ShellUser> users() {
        return userService.getUsers().stream().map(user -> new ShellUser(user.id().value(), user.label(), user.email(),
                user.lastLoginAt() == null ? Instant.EPOCH : user.lastLoginAt())).toList();
    }
}
