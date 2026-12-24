package ai.mindconnect.shell.identity;

import ai.mindconnect.shell.contribution.NavigationEntry;
import ai.mindconnect.shell.contribution.ShellModule;
import ai.mindconnect.shell.contribution.ShellViewer;
import ai.mindconnect.ui.endpoint.UiEndpoints;

import java.util.List;

/**
 * The shell's own screens — the viewer's account and the people of the installation — contributed the way any
 * application's are. They sit behind the user in the header, not in the app bar.
 */
public final class AccountShellModule implements ShellModule {

    private static final String APP = "account";

    private final ShellUserService users;
    private final ShellApiTokenService tokens;

    public AccountShellModule(ShellUserService users, ShellApiTokenService tokens) {
        this.users = users;
        this.tokens = tokens;
    }

    @Override
    public String id() {
        return APP;
    }

    @Override
    public List<NavigationEntry> navigation(ShellViewer viewer) {
        return List.of(new NavigationEntry(APP, "account", "My account", AccountUiService.PAGE, "user"),
                new NavigationEntry(APP, "users", "People", UserListUiService.PAGE, "users"));
    }

    @Override
    public List<UiEndpoints> screens() {
        return List.of(AccountBinding.bind(new AccountUiService(tokens)),
                UserListBinding.bind(new UserListUiService(users)));
    }
}
