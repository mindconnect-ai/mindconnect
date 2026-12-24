package ai.mindconnect.shell.mindconnect;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.shell.contribution.ShellViewer;
import ai.mindconnect.shell.identity.ShellUser;
import ai.mindconnect.shell.identity.ShellUserService;
import ai.mindconnect.user.port.in.UserService;

import java.time.Instant;
import java.util.List;

/** The shell's people are mindconnect's users, so both show the same ones and a sign-in is recorded once. */
final class MindconnectShellUserService implements ShellUserService {

    private final UserService users;

    MindconnectShellUserService(UserService users) {
        this.users = users;
    }

    @Override
    public void recordSignIn(ShellViewer viewer, String email) {
        users.recordLogin(UserId.of(viewer.id()), viewer.id(), null, viewer.name(), email);
    }

    @Override
    public List<ShellUser> users() {
        return users.getUsers().stream().map(user -> new ShellUser(user.id().value(), user.label(), user.email(),
                user.lastLoginAt() == null ? Instant.EPOCH : user.lastLoginAt())).toList();
    }
}
