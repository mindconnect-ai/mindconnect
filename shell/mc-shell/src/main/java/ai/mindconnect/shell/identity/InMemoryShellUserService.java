package ai.mindconnect.shell.identity;

import ai.mindconnect.shell.contribution.ShellViewer;

import java.time.Clock;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** The people who signed in since the process started. */
public final class InMemoryShellUserService implements ShellUserService {

    private final Clock clock;
    private final Map<String, ShellUser> users = new ConcurrentHashMap<>();

    public InMemoryShellUserService(Clock clock) {
        this.clock = clock;
    }

    @Override
    public void recordSignIn(ShellViewer viewer, String email) {
        users.put(viewer.id(), new ShellUser(viewer.id(), viewer.name(), email, clock.instant()));
    }

    @Override
    public List<ShellUser> users() {
        return users.values().stream().sorted(Comparator.comparing(ShellUser::name)).toList();
    }
}
